const currentPath = window.location.pathname;
const navLinks = [...document.querySelectorAll('[data-nav-link], .public-links a[href]')];
const activeLink = navLinks
    .filter(link => currentPath === link.pathname || (link.pathname !== '/' && currentPath.startsWith(link.pathname + '/')))
    .sort((first, second) => second.pathname.length - first.pathname.length)[0];
activeLink?.setAttribute('aria-current', 'page');

const photoInput = document.querySelector('[data-photo-input]');
const preview = document.querySelector('[data-photo-preview]');
const feedback = document.querySelector('[data-photo-feedback]');
const thumbnailUrls = [];

function releaseThumbnails() {
    for (const url of thumbnailUrls.splice(0)) URL.revokeObjectURL(url);
}

function renderPhotoPreviews() {
    releaseThumbnails();
    preview.replaceChildren();
    const files = Array.from(photoInput.files);
    let error = '';
    if (photoInput.multiple && files.length > 3) {
        error = 'Choose no more than three photos.';
    } else if (files.some(file => file.size > 5 * 1024 * 1024 || file.size === 0)) {
        error = 'Each photo must be larger than zero bytes and no more than 5 MB.';
    } else if (files.some(file => file.type && !['image/jpeg', 'image/png'].includes(file.type))) {
        error = 'Choose JPEG or PNG photos.';
    }
    photoInput.setCustomValidity(error);
    feedback.textContent = error;
    feedback.hidden = !error;
    preview.hidden = Boolean(error) || files.length === 0;
    if (error) return;

    for (const file of files) {
        const item = document.createElement('li');
        const thumbnail = document.createElement('img');
        const name = document.createElement('span');
        const url = URL.createObjectURL(file);
        thumbnailUrls.push(url);
        thumbnail.src = url;
        thumbnail.alt = '';
        name.textContent = file.name;
        const remove = document.createElement('button');
        remove.type = 'button';
        remove.className = 'text-button';
        remove.textContent = 'Remove';
        remove.setAttribute('aria-label', `Remove ${file.name}`);
        remove.addEventListener('click', () => {
            const remaining = new DataTransfer();
            for (const current of files) if (current !== file) remaining.items.add(current);
            photoInput.files = remaining.files;
            renderPhotoPreviews();
            photoInput.focus();
        });
        item.append(thumbnail, name, remove);
        preview.append(item);
    }
}

if (photoInput) {
    photoInput.addEventListener('change', renderPhotoPreviews);
    window.addEventListener('pagehide', event => {
        if (!event.persisted) releaseThumbnails();
    });
}

document.documentElement.dataset.uiReady = '';
const sidebar = document.querySelector('#app-sidebar');
const drawerButton = document.querySelector('[data-sidebar-open]');
const collapseButton = document.querySelector('[data-sidebar-collapse]');
const mobileLayout = window.matchMedia('(max-width: 860px)');

function closeDrawer(restoreFocus = true) {
    if (!document.body.classList.contains('sidebar-open')) return;
    document.body.classList.remove('sidebar-open');
    drawerButton?.setAttribute('aria-expanded', 'false');
    if (restoreFocus) drawerButton?.focus();
}

drawerButton?.addEventListener('click', () => {
    if (document.body.classList.contains('sidebar-open')) {
        closeDrawer();
        return;
    }
    document.body.classList.add('sidebar-open');
    drawerButton.setAttribute('aria-expanded', 'true');
    sidebar.querySelector('[aria-current="page"], [data-nav-link]')?.focus();
});
document.querySelector('[data-sidebar-close]')?.addEventListener('click', () => closeDrawer());
mobileLayout.addEventListener('change', () => closeDrawer(false));

collapseButton?.addEventListener('click', () => {
    const collapsed = document.body.classList.toggle('sidebar-collapsed');
    collapseButton.setAttribute('aria-expanded', String(!collapsed));
    collapseButton.setAttribute('aria-label', collapsed ? 'Expand navigation' : 'Collapse navigation');
});

const profileMenu = document.querySelector('.profile-menu');
document.addEventListener('click', event => {
    if (profileMenu?.open && !profileMenu.contains(event.target)) profileMenu.open = false;
});
document.addEventListener('keydown', event => {
    if (event.key !== 'Escape') return;
    if (profileMenu?.open) {
        profileMenu.open = false;
        profileMenu.querySelector('summary').focus();
    } else {
        closeDrawer();
    }
});

for (const button of document.querySelectorAll('[data-password-toggle]')) {
    const input = document.getElementById(button.getAttribute('aria-controls'));
    if (!input) continue;
    button.hidden = false;
    button.addEventListener('click', () => {
        const show = input.type === 'password';
        input.type = show ? 'text' : 'password';
        button.textContent = show ? 'Hide password' : 'Show password';
    });
}

for (const form of document.querySelectorAll('[data-account-access]')) {
    const role = form.elements.role;
    const operator = form.elements.operatorId;
    function updateOperator() {
        const team = role.value === 'TECHNICAL_TEAM';
        operator.disabled = !team;
        operator.required = team;
    }
    role.addEventListener('change', updateOperator);
    updateOperator();
}

const evidenceDialog = document.querySelector('[data-evidence-dialog]');
if (evidenceDialog?.showModal) {
    const image = evidenceDialog.querySelector('img');
    const message = evidenceDialog.querySelector('[role="status"]');
    for (const link of document.querySelectorAll('[data-evidence-link]')) {
        const thumb = link.querySelector('img');
        const showFallback = () => {
            thumb.hidden = true;
            if (!link.querySelector('[data-thumbnail-fallback]')) {
                const fallback = document.createElement('span');
                fallback.dataset.thumbnailFallback = '';
                fallback.textContent = 'Preview unavailable. Open photo.';
                link.append(fallback);
            }
        };
        thumb.addEventListener('error', showFallback);
        if (thumb.complete && !thumb.naturalWidth) showFallback();
        link.addEventListener('click', event => {
            if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
            event.preventDefault();
            image.alt = thumb.alt;
            image.hidden = false;
            message.hidden = true;
            image.src = link.href;
            evidenceDialog.showModal();
        });
    }
    image.addEventListener('error', () => {
        image.hidden = true;
        message.hidden = false;
    });
    evidenceDialog.addEventListener('close', () => image.removeAttribute('src'));
}

const catalogueSearch = document.querySelector('[data-catalogue-search]');
if (catalogueSearch) {
    catalogueSearch.hidden = false;
    const field = catalogueSearch.querySelector('input');
    const categories = Array.from(document.querySelectorAll('[data-catalogue-category]'));
    const empty = document.querySelector('[data-catalogue-empty]');
    const matches = (row, query) => `${row.dataset.code} ${row.dataset.label}`.toLowerCase().includes(query);
    field.addEventListener('input', () => {
        const query = field.value.trim().toLowerCase();
        for (const category of categories) {
            const categoryMatch = matches(category.querySelector('[data-edit-category]'), query);
            const rows = Array.from(category.querySelectorAll('[data-catalogue-fault]'));
            for (const row of rows) row.hidden = !(categoryMatch || matches(row.querySelector('button'), query));
            category.hidden = !categoryMatch && rows.every(row => row.hidden);
        }
        empty.hidden = categories.some(category => !category.hidden);
    });
    for (const button of document.querySelectorAll('[data-edit-category], [data-edit-fault]')) {
        button.hidden = false;
        button.addEventListener('click', () => {
            const form = document.querySelector(button.dataset.category ? '[data-fault-editor]' : '[data-category-editor]');
            form.elements.code.value = button.dataset.code;
            form.elements.label.value = button.dataset.label;
            if (button.dataset.category) form.elements.category.value = button.dataset.category;
            form.elements.label.focus();
        });
    }
}

for (const form of document.querySelectorAll('[data-account-access]')) {
    const role = form.elements.role;
    const suspended = form.elements.suspended;
    const operator = form.elements.operatorId;
    const original = [role.value, operator.value, suspended.checked];
    form.addEventListener('submit', event => {
        const changed = role.value !== original[0] || operator.value !== original[1] || suspended.checked !== original[2];
        if (changed && !window.confirm('Save this account access change? Existing sessions may end.')) event.preventDefault();
    });
}
