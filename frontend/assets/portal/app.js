import { loadAssets } from '../components/artwork.js';
import { symbol } from '../components/symbols.js';
import { toast } from '../components/toast.js';
import * as prefs from '../prefs.js';
import { portalApi } from './api.js';
import { renderCharacterRow, renderCharacterDetail } from './characters.js';

const $ = (selector) => document.querySelector(selector);

let authMode = 'login';
let activeRequests = null;
let deleteTarget = null;
let loadGeneration = 0;

function el(tag, text, className) {
    const node = document.createElement(tag);
    if (text !== undefined && text !== null) node.textContent = String(text);
    if (className) node.className = className;
    return node;
}

function paintBrand() {
    const mark = symbol('brand');
    if (!mark) return;
    for (const slot of document.querySelectorAll('.brand-mark')) {
        if (!slot.querySelector('.ui-icon')) slot.append(symbol('brand'));
    }
    const image = mark.querySelector('image');
    const favicon = $('#favicon');
    if (favicon && image) favicon.href = image.getAttribute('href');
}

function updateThemeLabels() {
    const current = prefs.read('theme');
    const label = current === 'catppuccin' ? 'Theme: Catppuccin' : 'Theme: Tortodrone';
    const nextLabel =
        current === 'catppuccin' ? 'Switch to Tortodrone theme' : 'Switch to Catppuccin theme';
    for (const btn of [$('#auth-theme'), $('#portal-theme')]) {
        if (!btn) continue;
        btn.textContent = label;
        btn.title = nextLabel;
        btn.setAttribute('aria-label', nextLabel);
    }
}

function toggleTheme() {
    const next = prefs.read('theme') === 'catppuccin' ? 'tortodrone' : 'catppuccin';
    prefs.write('theme', next);
    updateThemeLabels();
}

function setAuthMode(mode) {
    authMode = mode === 'register' ? 'register' : 'login';
    const isRegister = authMode === 'register';
    const form = $('#auth-form');
    $('#tab-login').setAttribute('aria-selected', String(!isRegister));
    $('#tab-register').setAttribute('aria-selected', String(isRegister));
    $('#auth-title').textContent = isRegister ? 'Create account' : 'Sign in';
    $('#auth-description').textContent = isRegister
        ? 'Create a game account to play Spiral Knights and manage your knights here.'
        : 'Use your game account username and password.';
    $('#register-fields').hidden = !isRegister;
    const confirmInput = form.elements.passwordConfirmation;
    confirmInput.disabled = !isRegister;
    confirmInput.required = isRegister;
    if (!isRegister) confirmInput.value = '';
    const passwordInput = form.elements.password;
    passwordInput.autocomplete = isRegister ? 'new-password' : 'current-password';
    passwordInput.minLength = isRegister ? 8 : 0;
    $('#auth-submit').textContent = isRegister ? 'Create account' : 'Sign in';
    $('#auth-help').textContent = isRegister
        ? 'Usernames need 3–32 characters starting with a letter. Passwords need 8–128 characters.'
        : 'New accounts can log into the Spiral Knights client right away.';
    $('#auth-error').textContent = '';
}

function syncHeaderSession() {
    const session = portalApi.session;
    if (!session) return;
    $('#portal-username').textContent = session.username;
    const gmBadge = $('#portal-gm-badge');
    const adminLink = $('#portal-admin-link');
    const showAdmin = Boolean(session.gameMaster && session.adminUrl);
    gmBadge.hidden = !showAdmin;
    adminLink.hidden = !showAdmin;
    if (showAdmin) {
        adminLink.href = session.adminUrl;
    } else {
        adminLink.removeAttribute('href');
    }
}

function currentRoute() {
    const raw = (location.hash || '').replace(/^#/, '');
    if (raw.startsWith('character/')) {
        try {
            const name = decodeURIComponent(raw.slice('character/'.length));
            if (name) return { page: 'character', name };
        } catch {
            /* Fall back to character list. */
        }
    }
    return { page: 'characters' };
}

function showSignedOut() {
    loadGeneration++;
    activeRequests?.abort();
    portalApi.session = null;
    closeDialog($('#password-dialog'));
    closeDialog($('#delete-dialog'));
    $('#portal-shell').hidden = true;
    $('#auth-view').hidden = false;
    $('#portal-content').replaceChildren();
    $('#auth-form').reset();
    setAuthMode('login');
}

function showSignedIn() {
    $('#auth-view').hidden = true;
    $('#portal-shell').hidden = false;
    syncHeaderSession();
    renderRoute();
}

async function renderRoute() {
    if (!portalApi.session) return;
    const gen = ++loadGeneration;
    activeRequests?.abort();
    activeRequests = new AbortController();
    const signal = activeRequests.signal;
    const route = currentRoute();
    const headingActions = $('#portal-heading-actions');
    const content = $('#portal-content');

    headingActions.replaceChildren();
    content.replaceChildren(el('p', 'Loading…', 'loading'));

    if (route.page === 'character') {
        $('#portal-title').textContent = route.name;
        $('#portal-description').textContent =
            'Read-only overview of equipment, saved loadouts, and inventory.';
        const back = el('button', '← Back to my characters', 'secondary sm');
        back.type = 'button';
        back.onclick = () => {
            location.hash = '#characters';
        };
        const refresh = el('button', 'Refresh', 'quiet sm');
        refresh.type = 'button';
        refresh.onclick = () => renderRoute();
        headingActions.append(back, refresh);

        try {
            const detail = await portalApi.character(route.name, signal);
            if (gen !== loadGeneration) return;
            $('#portal-title').textContent = detail.name;
            content.replaceChildren(renderCharacterDetail(detail));
        } catch (error) {
            if (signal.aborted || gen !== loadGeneration) return;
            if (error.status === 401) {
                showSignedOut();
                return;
            }
            const panel = el('div', null, 'panel stack-tight');
            panel.append(
                el('p', error.message || 'Could not load knight details.', 'error'),
                el(
                    'p',
                    'Return to your character list to choose another knight.',
                    'muted'
                )
            );
            content.replaceChildren(panel);
        }
        return;
    }

    $('#portal-title').textContent = 'My characters';
    $('#portal-description').textContent =
        'Select a knight to inspect equipment, saved loadouts, and inventory.';
    const refresh = el('button', 'Refresh', 'quiet sm');
    refresh.type = 'button';
    refresh.onclick = () => renderRoute();
    headingActions.append(refresh);

    try {
        const data = await portalApi.characters(signal);
        if (gen !== loadGeneration) return;
        content.replaceChildren(
            renderCharacterRow(data, {
                onSelect: (knight) => {
                    location.hash = '#character/' + encodeURIComponent(knight.name);
                },
                onDelete: (knight) => openDeleteDialog(knight)
            })
        );
    } catch (error) {
        if (signal.aborted || gen !== loadGeneration) return;
        if (error.status === 401) {
            showSignedOut();
            return;
        }
        content.replaceChildren(el('p', error.message || 'Could not load characters.', 'error'));
    }
}

function openDialog(dialog) {
    if (!dialog) return;
    document.documentElement.classList.add('dialog-open');
    if (!dialog.open) dialog.showModal();
}

function closeDialog(dialog) {
    if (!dialog) return;
    if (dialog.open) dialog.close();
    if (!document.querySelector('dialog[open]')) {
        document.documentElement.classList.remove('dialog-open');
    }
}

function openPasswordDialog() {
    const form = $('#password-form');
    form.reset();
    $('#password-error').textContent = '';
    $('#password-submit').disabled = false;
    openDialog($('#password-dialog'));
    form.elements.currentPassword.focus();
}

function openDeleteDialog(knight) {
    deleteTarget = knight;
    const form = $('#delete-form');
    form.reset();
    $('#delete-error').textContent = '';
    $('#delete-expected-name').textContent = knight.name;
    $('#delete-warning').textContent = knight.online
        ? `Deleting ${knight.name} is permanent and cannot be undone. Because this knight is currently online, the active game session will be disconnected first.`
        : `Deleting ${knight.name} is permanent and cannot be undone.`;
    $('#delete-submit').disabled = true;
    openDialog($('#delete-dialog'));
    form.elements.nameConfirmation.focus();
}

// Event bindings
$('#tab-login').onclick = () => setAuthMode('login');
$('#tab-register').onclick = () => setAuthMode('register');
$('#auth-theme').onclick = toggleTheme;
$('#portal-theme').onclick = toggleTheme;

$('#auth-form').onsubmit = async (event) => {
    event.preventDefault();
    const form = event.currentTarget;
    const submit = $('#auth-submit');
    const errorNode = $('#auth-error');
    errorNode.textContent = '';
    const username = form.elements.username.value.trim();
    const password = form.elements.password.value;
    if (authMode === 'register') {
        const confirmation = form.elements.passwordConfirmation.value;
        if (password !== confirmation) {
            errorNode.textContent = 'Passwords do not match';
            return;
        }
    }
    submit.disabled = true;
    try {
        if (authMode === 'register') {
            await portalApi.register(
                username,
                password,
                form.elements.passwordConfirmation.value
            );
            toast('Account created. You can now log into the game client.', 'success');
        } else {
            await portalApi.login(username, password);
        }
        form.reset();
        location.hash = '#characters';
        showSignedIn();
    } catch (error) {
        errorNode.textContent = error.message || 'Sign in failed';
    } finally {
        submit.disabled = false;
    }
};

$('#portal-logout').onclick = async () => {
    await portalApi.logout();
    location.hash = '';
    showSignedOut();
};

$('#portal-password').onclick = openPasswordDialog;
$('#password-close').onclick = () => closeDialog($('#password-dialog'));
$('#password-cancel').onclick = () => closeDialog($('#password-dialog'));
$('#password-dialog').addEventListener('close', () => closeDialog($('#password-dialog')));

$('#password-form').onsubmit = async (event) => {
    event.preventDefault();
    const form = event.currentTarget;
    const errorNode = $('#password-error');
    const submit = $('#password-submit');
    errorNode.textContent = '';
    const currentPassword = form.elements.currentPassword.value;
    const password = form.elements.password.value;
    const confirmation = form.elements.passwordConfirmation.value;
    if (password !== confirmation) {
        errorNode.textContent = 'Passwords do not match';
        return;
    }
    submit.disabled = true;
    try {
        await portalApi.changePassword(currentPassword, password, confirmation);
        syncHeaderSession();
        closeDialog($('#password-dialog'));
        toast('Password updated. Other portal sessions have been signed out.', 'success');
    } catch (error) {
        if (error.status === 401) {
            showSignedOut();
            return;
        }
        errorNode.textContent = error.message || 'Could not update password';
    } finally {
        submit.disabled = false;
    }
};

$('#delete-close').onclick = () => closeDialog($('#delete-dialog'));
$('#delete-cancel').onclick = () => closeDialog($('#delete-dialog'));
$('#delete-dialog').addEventListener('close', () => closeDialog($('#delete-dialog')));

$('#delete-form').elements.nameConfirmation.oninput = (event) => {
    $('#delete-submit').disabled =
        !deleteTarget || event.currentTarget.value !== deleteTarget.name;
};

$('#delete-form').onsubmit = async (event) => {
    event.preventDefault();
    if (!deleteTarget) return;
    const form = event.currentTarget;
    const errorNode = $('#delete-error');
    const submit = $('#delete-submit');
    const typed = form.elements.nameConfirmation.value;
    errorNode.textContent = '';
    if (typed !== deleteTarget.name) {
        errorNode.textContent = 'Type the exact knight name to confirm deletion.';
        return;
    }
    submit.disabled = true;
    try {
        const deletedName = deleteTarget.name;
        await portalApi.deleteCharacter(deletedName, typed);
        syncHeaderSession();
        closeDialog($('#delete-dialog'));
        deleteTarget = null;
        toast(`Deleted knight ${deletedName}.`, 'success');
        if (currentRoute().page === 'character') {
            location.hash = '#characters';
        } else {
            renderRoute();
        }
    } catch (error) {
        if (error.status === 401) {
            showSignedOut();
            return;
        }
        errorNode.textContent = error.message || 'Could not delete knight';
        submit.disabled = false;
    }
};

$('.skip').onclick = (event) => {
    event.preventDefault();
    $('#portal-main')?.focus();
};

window.addEventListener('hashchange', () => {
    if (portalApi.session) renderRoute();
});

document.addEventListener('symbols-ready', paintBrand);
prefs.subscribe(updateThemeLabels);

async function boot() {
    updateThemeLabels();
    setAuthMode('login');
    await loadAssets();
    paintBrand();
    try {
        const session = await portalApi.restore();
        if (session) {
            showSignedIn();
        } else {
            showSignedOut();
        }
    } catch {
        showSignedOut();
    }
}

boot();
