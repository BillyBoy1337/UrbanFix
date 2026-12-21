const search = document.querySelector('#asset-search');
const locate = search?.querySelector('[data-locate]');
if (locate) {
    const notice = document.querySelector('#location-status');
    locate.hidden = false;
    locate.addEventListener('click', () => {
        if (!navigator.geolocation) {
            notice.textContent = 'Location is unavailable. Enter coordinates or search by zone.';
            return;
        }
        locate.disabled = true;
        notice.textContent = 'Finding your location…';
        navigator.geolocation.getCurrentPosition(({coords}) => {
            search.elements.latitude.value = coords.latitude.toFixed(6);
            search.elements.longitude.value = coords.longitude.toFixed(6);
            notice.textContent = 'Location added.';
            locate.disabled = false;
        }, () => {
            notice.textContent = 'Location could not be retrieved. Enter coordinates or search by zone.';
            locate.disabled = false;
        }, {timeout: 8000});
    });
}

const panel = document.querySelector('[data-map-panel]');
if (panel && window.L) {
    // Delay the tiles and map initialization when analytics places the map below the fold.
    if ('IntersectionObserver' in window) {
        const observer = new IntersectionObserver(entries => {
            if (!entries.some(entry => entry.isIntersecting)) return;
            observer.disconnect();
            initializeMap(panel);
        }, {rootMargin: '120px'});
        observer.observe(panel);
    } else {
        initializeMap(panel);
    }
} else if (panel) {
    panel.querySelector('[data-map-canvas]').hidden = true;
    panel.querySelector('[data-map-warning]').hidden = false;
}

function initializeMap(panel) {
    const canvas = panel.querySelector('[data-map-canvas]');
    const mode = panel.dataset.mapMode;
    const map = L.map(canvas, {scrollWheelZoom: false, maxZoom: 19}).setView([39.822, -7.491], 13);
    const tiles = L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
        maxZoom: 19,
        attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'
    });
    const warning = panel.querySelector('[data-map-warning]');
    const retry = panel.querySelector('[data-map-retry]');
    let failedTiles = false;
    tiles.on('loading', () => { failedTiles = false; });
    tiles.on('tileerror', () => {
        failedTiles = true;
        warning.hidden = false;
        retry.hidden = false;
    });
    tiles.on('load', () => { if (!failedTiles) warning.hidden = true; });
    retry.addEventListener('click', () => tiles.redraw());
    tiles.addTo(map);

    const records = [...document.querySelectorAll('[data-map-result]')].flatMap(card => {
        const point = readPoint(card);
        const link = card.querySelector('h3 a');
        return point && link ? [{point, card, link}] : [];
    });
    const density = [...document.querySelectorAll('[data-heat]')].flatMap(cell => {
        const point = readPoint(cell);
        const count = Number(cell.dataset.heat);
        return point && count > 0 ? [{point, count}] : [];
    });
    for (const {point, count} of density) {
        const strength = Math.min(1, Math.log2(count + 1) / 4);
        L.circleMarker(point, {
            radius: 9 + 27 * strength,
            color: '#6941c6',
            fillColor: count >= 5 ? '#4a1fb8' : count >= 2 ? '#7950d2' : '#a78bfa',
            weight: 1.5,
            fillOpacity: .2 + strength * .4
        }).addTo(map).bindTooltip(`${count} ${count === 1 ? 'incident' : 'incidents'}`);
    }

    const points = [...records, ...density].map(item => item.point);
    const main = mainCluster(map, points);
    const distant = points.length - main.length;
    if (distant) {
        const note = panel.querySelector('[data-map-distant]');
        const showAll = panel.querySelector('[data-map-all]');
        note.textContent = `${distant} distant ${distant === 1 ? 'location is' : 'locations are'} outside this view.`;
        note.hidden = false;
        showAll.hidden = false;
        showAll.addEventListener('click', () => {
            setMapVisible(true);
            map.fitBounds(points, {padding: [36, 36], animate: false});
        });
    }
    function reset() {
        if (main.length) map.fitBounds(main, {padding: [36, 36], maxZoom: 15, animate: false});
        else map.setView([39.822, -7.491], 13, {animate: false});
    }
    reset();

    let selected;
    const layer = L.layerGroup().addTo(map);
    const recordMarkers = new Map();
    function select(record) {
        if (selected) delete selected.card.dataset.selected;
        selected = record;
        record.card.dataset.selected = '';
        for (const marker of new Set(recordMarkers.values())) {
            const icon = marker.getElement()?.firstElementChild;
            if (icon) icon.toggleAttribute('data-selected', marker === recordMarkers.get(record));
        }
    }
    function renderMarkers() {
        layer.clearLayers();
        recordMarkers.clear();
        const groups = new Map();
        for (const record of records) {
            const projected = map.project(record.point);
            const key = `${Math.round(projected.x / 44)}:${Math.round(projected.y / 44)}`;
            if (!groups.has(key)) groups.set(key, []);
            groups.get(key).push(record);
        }
        for (const group of groups.values()) {
            const first = group[0];
            const clustered = group.length > 1;
            const title = clustered ? `${group.length} nearby results` : first.link.textContent.trim();
            const marker = L.marker(first.point, {
                icon: mapIcon(first, mode, group.length),
                title,
                alt: title,
                riseOnHover: true
            }).addTo(layer);
            marker.getElement()?.setAttribute('aria-label', title);
            marker.bindPopup(() => popup(group, mode, record => {
                select(record);
                record.card.scrollIntoView({block: 'nearest'});
                record.link.focus({preventScroll: true});
            }));
            marker.on('popupopen', () => {
                if (!clustered) select(first);
            });
            for (const record of group) recordMarkers.set(record, marker);
        }
        if (selected) select(selected);
    }
    renderMarkers();
    map.on('zoomend', renderMarkers);
    for (const record of records) {
        const button = record.card.querySelector('[data-map-focus]');
        if (!button) continue;
        button.hidden = false;
        button.addEventListener('click', () => {
            setMapVisible(true);
            select(record);
            map.setView(record.point, Math.max(map.getZoom(), 17), {animate: false});
            recordMarkers.get(record)?.openPopup();
            canvas.scrollIntoView({block: 'nearest'});
        });
    }

    panel.querySelector('[data-map-controls]').hidden = false;
    panel.querySelector('[data-map-reset]').addEventListener('click', () => {
        setMapVisible(true);
        reset();
    });
    const toggle = panel.querySelector('[data-map-toggle]');
    function setMapVisible(visible) {
        if (!toggle || canvas.hidden === !visible) return;
        canvas.hidden = !visible;
        toggle.setAttribute('aria-expanded', String(visible));
        toggle.textContent = visible ? 'Hide map' : 'Show map';
        if (visible) map.invalidateSize({pan: false});
    }
    toggle?.addEventListener('click', () => setMapVisible(canvas.hidden));
    const fullscreen = panel.querySelector('[data-map-fullscreen]');
    if (document.fullscreenEnabled && panel.requestFullscreen) {
        fullscreen.hidden = false;
        fullscreen.addEventListener('click', async () => {
            if (document.fullscreenElement) await document.exitFullscreen();
            else {
                setMapVisible(true);
                await panel.requestFullscreen();
            }
        });
        document.addEventListener('fullscreenchange', () => {
            fullscreen.textContent = document.fullscreenElement === panel ? 'Exit full screen' : 'Full screen';
            map.invalidateSize({pan: false});
        });
    }
}

// Frame the main locality. A far-off point stays on the map but does not force a country-wide zoom.
function mainCluster(map, points) {
    if (points.length < 3) return points;
    const median = values => values.sort((a, b) => a - b)[Math.floor(values.length / 2)];
    const centre = [median(points.map(point => point[0])), median(points.map(point => point[1]))];
    const distances = points.map(point => map.distance(centre, point));
    const limit = Math.max(20000, 6 * median([...distances]));
    return points.filter((point, index) => distances[index] <= limit);
}

function readPoint(element) {
    const latitude = Number.parseFloat(element.dataset.lat);
    const longitude = Number.parseFloat(element.dataset.lon);
    return Number.isFinite(latitude) && Number.isFinite(longitude) ? [latitude, longitude] : null;
}

const toneLabels = {
    healthy: 'No active reports', reported: 'Reported fault', urgent: 'High severity',
    repair: 'Repair in progress', closed: 'Completed or rejected', unknown: 'Fault status unavailable'
};

function tone(record, mode) {
    if (mode === 'charger') {
        const value = record.card.dataset.tone;
        return Object.hasOwn(toneLabels, value) ? value : 'unknown';
    }
    const {state, severity} = record.card.dataset;
    if (['RESOLVED', 'CLOSED', 'REJECTED'].includes(state)) return 'closed';
    if (state === 'IN_PROGRESS') return 'repair';
    return Number(severity) >= 3 ? 'urgent' : 'reported';
}

function mapIcon(record, mode, count) {
    const icon = document.createElement('span');
    icon.className = 'map-pin';
    if (count > 1) {
        icon.classList.add('map-cluster');
        icon.textContent = count;
    } else {
        icon.dataset.tone = tone(record, mode);
        // Use only static SVG paths. All record text is added via textContent.
        icon.innerHTML = mode === 'charger'
            ? '<svg aria-hidden="true" viewBox="0 0 24 24"><path d="M13 2 5 13h6l-1 9 9-12h-6l1-8Z"/></svg>'
            : '<svg aria-hidden="true" viewBox="0 0 24 24"><path d="M12 2 1 22h22L12 2zm-1 7h2v6h-2zm0 8h2v2h-2z" fill-rule="evenodd"/></svg>';
    }
    return L.divIcon({className: 'urbanfix-marker', html: icon, iconSize: [34, 34], iconAnchor: [17, 17], popupAnchor: [0, -16]});
}

function popup(group, mode, showResult) {
    const content = document.createElement('div');
    content.className = 'map-popover';
    const list = document.createElement('ul');
    for (const record of group) {
        const item = document.createElement('li');
        const link = document.createElement('a');
        link.href = record.link.href;
        link.textContent = record.link.textContent;
        const status = document.createElement('p');
        status.textContent = toneLabels[tone(record, mode)];
        const button = document.createElement('button');
        button.type = 'button';
        button.className = 'text-button';
        button.textContent = 'Show in results';
        button.addEventListener('click', () => showResult(record));
        item.append(link, status, button);
        list.append(item);
    }
    content.append(list);
    return content;
}
