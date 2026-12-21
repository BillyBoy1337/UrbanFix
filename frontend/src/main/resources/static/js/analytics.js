'use strict';

const trendHost = document.querySelector('[data-incident-trend]');
const trendRows = document.querySelectorAll('[data-trend-values] tbody tr');

if (trendHost && trendRows.length) {
    const days = Array.from(trendRows, row => ({
        date: row.cells[0].textContent,
        values: Array.from(row.cells).slice(1).map(cell => Number(cell.textContent))
    }));
    const series = ['Reported', 'Resolved', 'Closed', 'Unresolved from this period'];
    const svg = (tag, attributes = {}) => {
        const node = document.createElementNS('http://www.w3.org/2000/svg', tag);
        for (const [key, value] of Object.entries(attributes)) node.setAttribute(key, value);
        return node;
    };
    const left = 46;
    const right = 684;
    const top = 12;
    const baseline = 135;
    const largest = Math.max(1, ...days.flatMap(day => day.values));
    const x = index => left + (right - left) * index / Math.max(1, days.length - 1);
    const y = value => baseline - (baseline - top) * value / largest;
    const chart = svg('svg', {viewBox: '0 0 700 154', class: 'trend-chart', 'aria-hidden': 'true'});
    const guide = svg('line', {y1: top, y2: baseline, class: 'trend-guide'});
    const legend = document.createElement('ul');
    legend.className = 'trend-legend';
    const ticks = new Set([0, Math.floor(largest / 2), largest]);
    for (const tick of ticks) {
        chart.append(svg('line', {x1: left, x2: right, y1: y(tick), y2: y(tick), class: 'trend-grid'}));
        const label = svg('text', {x: left - 7, y: y(tick) + 4, 'text-anchor': 'end'});
        label.textContent = tick;
        chart.append(label);
    }
    chart.append(guide);
    for (const [index, name] of series.entries()) {
        const line = svg('polyline', {
            points: days.map((day, dayIndex) => `${x(dayIndex)},${y(day.values[index])}`).join(' '),
            class: `trend-series trend-series-${index}`, 'vector-effect': 'non-scaling-stroke'
        });
        chart.append(line);
        const item = document.createElement('li');
        const swatch = document.createElement('span');
        swatch.className = `trend-key trend-series-${index}`;
        swatch.setAttribute('aria-hidden', 'true');
        item.append(swatch, name);
        legend.append(item);
    }
    const slider = document.createElement('input');
    slider.type = 'range';
    slider.min = '0';
    slider.max = String(days.length - 1);
    slider.setAttribute('aria-label', 'Explore activity by date');
    const tooltip = document.createElement('p');
    tooltip.className = 'trend-readout';
    function select(index) {
        const day = days[index];
        guide.setAttribute('x1', x(index));
        guide.setAttribute('x2', x(index));
        slider.value = String(index);
        const counts = series.map((name, i) => `${name} ${day.values[i]}`);
        const summary = [day.date, ...counts].join(' · ');
        slider.setAttribute('aria-valuetext', summary.replaceAll(' · ', ', '));
        tooltip.textContent = summary;
    }
    slider.addEventListener('input', () => select(Number(slider.value)));
    chart.addEventListener('pointermove', event => {
        if (event.pointerType === 'touch') return;
        const point = new DOMPoint(event.clientX, event.clientY).matrixTransform(chart.getScreenCTM().inverse());
        const index = Math.round((point.x - left) / (right - left) * (days.length - 1));
        select(Math.max(0, Math.min(days.length - 1, index)));
    });
    trendHost.append(legend, chart, slider, tooltip);
    select(days.length - 1);
}
