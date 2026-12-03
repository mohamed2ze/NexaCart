const swagger = document.querySelector('#swagger-ui');
const sidebar = document.querySelector('.sidebar');
const index = document.querySelector('#endpoint-index');
const toggle = document.querySelector('.index-toggle');
const specLink = document.querySelector('.spec-link');

function updateCurrentLink() {
    const location = window.location.hash || '#overview';
    for (const link of index.querySelectorAll('a')) {
        if (location === link.hash || location.startsWith(`${link.hash}/`)) {
            link.setAttribute('aria-current', 'location');
        } else {
            link.removeAttribute('aria-current');
        }
    }
}

function buildIndex() {
    const groups = swagger.querySelectorAll('.opblock-tag');
    if (groups.length === 0) return;

    const generatedSpecLink = swagger.querySelector('.info .main a.link');
    if (generatedSpecLink) {
        specLink.href = generatedSpecLink.href;
        specLink.hidden = false;
        generatedSpecLink.hidden = true;
    }

    const endpoints = document.querySelector('#endpoint-groups');
    const administration = document.querySelector('#admin-groups');
    for (const group of groups) {
        const tagLink = group.querySelector('a[href^="#/"]');
        if (!tagLink) continue;

        const name = tagLink.textContent.trim();
        const isAdmin = name.startsWith('Admin ');
        const item = document.createElement('li');
        const link = document.createElement('a');
        link.href = tagLink.hash;
        link.textContent = isAdmin ? name.slice('Admin '.length) : name;
        if (isAdmin) link.setAttribute('aria-label', name);
        link.dataset.target = group.id;
        item.append(link);
        (isAdmin ? administration : endpoints).append(item);
    }

    if (administration.childElementCount > 0) {
        document.querySelector('#admin-heading').hidden = false;
        administration.hidden = false;
    }
    const schemas = swagger.querySelector('.models');
    if (schemas) {
        schemas.id = 'schemas';
        document.querySelector('#schema-link').hidden = false;
    }
    sidebar.hidden = false;
    updateCurrentLink();
    observer.disconnect();
    // Swagger uses replaceState when toggling operations, which does not emit hashchange.
    new MutationObserver(updateCurrentLink).observe(swagger, {
        subtree: true, attributes: true, attributeFilter: ['aria-expanded']
    });
}

toggle.addEventListener('click', () => {
    const expanded = toggle.getAttribute('aria-expanded') === 'true';
    toggle.setAttribute('aria-expanded', String(!expanded));
});

function focusSection(section) {
    section.tabIndex = -1;
    section.focus({preventScroll: true});
    section.scrollIntoView({block: 'start'});
}

document.querySelector('.skip-link').addEventListener('click', (event) => {
    event.preventDefault();
    focusSection(document.querySelector('#overview'));
});

index.addEventListener('click', (event) => {
    const link = event.target.closest('a');
    if (!link || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;

    const target = document.getElementById(link.dataset.target || link.hash.slice(1));
    if (!target) return;

    event.preventDefault();
    if (window.location.hash !== link.hash) {
        window.history.pushState(null, '', link.hash);
    }
    const expand = target.querySelector('.expand-operation[aria-expanded="false"]');
    expand?.click();
    toggle.setAttribute('aria-expanded', 'false');
    focusSection(target);
    updateCurrentLink();
});

window.addEventListener('hashchange', updateCurrentLink);
const observer = new MutationObserver(buildIndex);
observer.observe(swagger, {childList: true, subtree: true});
buildIndex();
