import { setSymbols } from './symbols.js';

let manifest = { items: {}, ui: {}, sprites: {} };

function el(tag, text, className) {
    const node = document.createElement(tag);
    if (text !== undefined && text !== null) node.textContent = String(text);
    if (className) node.className = className;
    return node;
}

function formatNumber(value) {
    return new Intl.NumberFormat().format(Number(value ?? 0));
}

export async function loadAssets() {
    try {
        const response = await fetch('/assets/game/manifest.json', { cache: 'no-cache' });
        if (response.ok) {
            manifest = await response.json();
            setSymbols(manifest.symbols, manifest.ui);
            document.dispatchEvent(new Event('symbols-ready'));
        }
    } catch {
        /* Every icon has a local fallback. */
    }
}

export function assetPath(value) {
    return typeof value === 'string' && /^[A-Za-z0-9_./-]+$/.test(value) && !value.includes('..')
        ? '/assets/game/' + value
        : null;
}

function fallbackLetter(root, config) {
    const name = String(config ?? '')
        .split('/')
        .at(-1)
        .replaceAll('_', ' ')
        .trim();
    root.dataset.missing = 'true';
    root.setAttribute('aria-hidden', 'true');
    root.append(el('span', name.slice(0, 1).toUpperCase() || '?', 'item-icon-letter'));
}

export function icon(config) {
    const root = el('span', null, 'item-icon'),
        source = assetPath(manifest.items?.[config]);
    if (source) {
        const image = el('img');
        image.src = source;
        image.alt = '';
        image.loading = 'lazy';
        image.decoding = 'async';
        image.onerror = () => {
            image.onerror = null;
            image.remove();
            fallbackLetter(root, config);
        };
        root.append(image);
    } else fallbackLetter(root, config);
    return root;
}

export function rarityLine(rarity) {
    const stars = Math.max(0, Math.min(5, Number(rarity) || 0));
    if (!stars) return null;
    const node = el('small', '★'.repeat(stars), 'item-rarity');
    node.setAttribute('role', 'img');
    node.title = `Rarity ${stars} of 5`;
    node.setAttribute('aria-label', `Rarity ${stars} of 5`);
    return node;
}

/** Unique Variants are three short labels at most, so a tile spells them out in its
    caption size. The client's full effect rows took half a card and stretched the whole
    grid row, leaving the other tiles blank. */
export function variantLines(labels) {
    const node = el('span', null, 'item-variants');
    for (const label of labels) node.append(el('small', `UV: ${label}`, 'item-variant'));
    return node;
}

export function currency(kind, value) {
    const root = el('span', null, 'currency'),
        source = assetPath(manifest.ui?.[kind]);
    root.append(el('span', formatNumber(value)));
    if (source) {
        const image = el('img');
        image.src = source;
        image.alt = '';
        image.onerror = () => {
            image.onerror = null;
            image.remove();
        };
        root.append(image);
    }
    if (!source) root.append(el('span', ' ' + kind, 'muted'));
    return root;
}

export function spriteIcon(config, iconTier) {
    const root = el('span', null, 'item-icon'),
        source = assetPath(manifest.sprites?.[`${config}:${iconTier}`]);
    if (source) {
        const image = el('img');
        image.src = source;
        image.alt = '';
        image.onerror = () => {
            image.onerror = null;
            image.remove();
        };
        root.append(image);
    }
    return root;
}

/** One exported UI asset by manifest key; a key the pack lacks yields nothing. */
export function uiArt(key) {
    const source = assetPath(manifest.ui?.[key]);
    if (!source) return null;
    const image = el('img');
    image.src = source;
    image.alt = '';
    image.setAttribute('aria-hidden', 'true');
    image.onerror = () => {
        image.onerror = null;
        image.remove();
    };
    return image;
}

export function effectIcon(kind = 'bonus') {
    const asset = kind === 'variant' ? 'variants' : kind,
        source = assetPath(manifest.ui?.[asset]);
    if (!source) return null;
    const image = el('img');
    image.src = source;
    image.alt = '';
    image.dataset.kind = kind;
    image.setAttribute('aria-hidden', 'true');
    image.onerror = () => {
        image.onerror = null;
        image.remove();
    };
    return image;
}
