/**
 * The narrow-screen behaviour is CSS-driven, so nothing would fail loudly if a
 * refactor dropped it. This test pins the contract: card rows with visible
 * labels, a clipped header row, and target sizes that survive a touch screen.
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const root = new URL('../../../', import.meta.url).pathname;
const components = readFileSync(`${root}frontend/assets/css/components.css`, 'utf8');
const base = readFileSync(`${root}frontend/assets/css/base.css`, 'utf8');
const layout = readFileSync(`${root}frontend/assets/css/layout.css`, 'utf8');
const table = readFileSync(`${root}frontend/admin/app/assets/components/table.js`, 'utf8');
const pages = readFileSync(`${root}frontend/assets/css/pages.css`, 'utf8');
const portalCss = readFileSync(`${root}frontend/assets/css/portal.css`, 'utf8');
const html = readFileSync(`${root}frontend/admin/app/index.html`, 'utf8');
const portalHtml = readFileSync(`${root}frontend/index.html`, 'utf8');

/**
 * The declarations inside the card-mode breakpoint. It is 900px, not 760px: at 844x390
 * (a landscape phone) the mail table was still a 1,051px table in a 522px pane, so the
 * actions column sat off-screen at rest and a row could not be acted on without
 * scrolling sideways.
 */
function mobileBlock(css) {
    const start = css.indexOf('@media (max-width: 900px)');
    assert.ok(start >= 0, 'components.css must keep a 900px card-mode breakpoint');
    let depth = 0;
    for (let index = css.indexOf('{', start); index < css.length; index++) {
        if (css[index] === '{') depth++;
        else if (css[index] === '}' && --depth === 0) return css.slice(start, index);
    }
    throw new Error('unbalanced breakpoint block');
}

test('the document declares a responsive viewport', () => {
    assert.match(html, /name="viewport"[^>]*width=device-width/);
    assert.match(portalHtml, /name="viewport"[^>]*width=device-width/);
});

test('tables become labelled cards below 900px', () => {
    const mobile = mobileBlock(components);
    assert.match(mobile, /\.data-table table\s*\{[^}]*display:\s*block/, 'table must leave grid layout');
    assert.match(mobile, /\.data-table thead\s*\{[^}]*clip-path/, 'the header row must be visually hidden');
    assert.match(
        mobile,
        /\.data-table td\s*\{[^}]*display:\s*flex[^}]*justify-content:\s*space-between/,
        'cells must put the label on the leading edge and the value on the trailing one'
    );
    assert.match(mobile, /\.data-table \.table-wrap\s*\{[^}]*overflow:\s*visible/, 'cards must not scroll');
    assert.match(components, /content:\s*attr\(data-label\)/, 'the card label reads data-label');
    assert.match(table, /dataset\.label|data-label/, 'cells must carry the label');
});

test('touch targets stay large enough on a phone', () => {
    const mobile = mobileBlock(components);
    assert.match(mobile, /min-block-size:\s*36px/, 'card actions need a 36px touch target');
    // Control heights come from tokens; the small step is the floor.
    const tokens = readFileSync(`${root}frontend/assets/css/tokens.css`, 'utf8');
    assert.match(tokens, /--control:\s*(?:36|4[0-9])px/, 'the default control height is at least 36px');
    assert.match(tokens, /--control-sm:\s*3[2-9]px/, 'the small control step stays above 32px');
    assert.match(base, /min-block-size:\s*var\(--control\)/, 'buttons take their height from the control token');
    assert.match(components, /\.select-target\s*\{[^}]*24px/, 'selection needs a 24px hit area');
});

/** Every `@media (max-width: …)` block in a stylesheet, as text. */
function narrowBlocks(css) {
    const blocks = [];
    for (const match of css.matchAll(/@media[^{]*max-width:[^{]*\{/g)) {
        let depth = 1;
        for (let index = match.index + match[0].length; index < css.length; index++) {
            if (css[index] === '{') depth++;
            else if (css[index] === '}' && --depth === 0) {
                blocks.push(css.slice(match.index, index));
                break;
            }
        }
    }
    return blocks;
}

test('page grids collapse before they can overflow', () => {
    // Wide deliverables inside a grid track are what push a page sideways, so
    // every multi-column page section needs a narrow-screen override.
    const narrow = narrowBlocks(pages);
    for (const selector of ['.news-workspace', '.equipment-grid', '.metric-strip'])
        assert.ok(
            narrow.some(
                (block) =>
                    block.includes(selector) && /grid-template-columns/.test(block)
            ),
            `${selector} needs a narrow-screen override in pages.css`
        );
});

test('the shell fits a 360px viewport', () => {
    // Wide minimums are the usual cause of horizontal overflow on phones, and they are
    // written both ways: `min-width` and `min-inline-size`. Scanning two of the four
    // sheets, in one spelling only, promised more than it checked.
    const sheets = {
        'base.css': base,
        'layout.css': layout,
        'components.css': components,
        'pages.css': pages,
        'portal.css': portalCss
    };
    for (const [name, css] of Object.entries(sheets)) {
        // Breakpoint *conditions* are not declarations: `@media (min-width: 1700px)`
        // is how a wide layout is opted into, not a 1,700px floor on every screen.
        const declarations = css.replace(/@media[^{]*\{/g, '{');
        for (const match of declarations.matchAll(/min-(?:width|inline-size):\s*(\d+)px/g))
            assert.ok(
                Number(match[1]) <= 360,
                `${name}: min-${match[0].split(':')[0].replace('min-', '')} of ${match[1]}px overflows a 360px viewport`
            );
    }
});

test('every touch target the coarse-pointer block sizes covers the drawer too', () => {
    // `#navigation a` is padding-only, so the short-viewport compaction in layout.css
    // left it at ~27px on a landscape phone — the most-tapped control on the device,
    // and the one selector the coarse-pointer list did not name.
    const coarse = pages.slice(pages.indexOf('@media (pointer: coarse)'));
    assert.match(coarse, /#navigation a\s*\{[^}]*min-block-size:\s*var\(--control-lg\)/);
    const tokens = readFileSync(`${root}frontend/assets/css/tokens.css`, 'utf8');
    assert.match(tokens, /--control-lg:\s*4[4-9]px/, 'the coarse-pointer step must clear 44px');
});

/** The declarations of the one rule whose selector is exactly `selector`. */
function ruleOf(css, selector) {
    const escaped = selector.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    const match = css.match(new RegExp(`(?:^|\\n)${escaped}\\s*\\{([^}]*)\\}`));
    return match ? match[1] : null;
}

test('the fixed-height shell grids hug their content', () => {
    // `#navigation` and `#page` fill the shell (`flex: 1 1 auto`), so their rows have a
    // definite height and `align-content: normal` — which computes to `stretch` — spends
    // every spare pixel on the auto tracks. On a 1440px-tall window that turned the 32px
    // nav rows into 53px (63px where a group had fewer rows to share the stretch), pulled
    // each group's heading away from its links, and stretched a short page's panels to the
    // viewport. Only a browser shows these numbers, so pin the declaration that keeps it
    // from coming back.
    for (const [selector, reason] of [
        ['#navigation', 'the rail fills the sidebar but its rows must not stretch'],
        ['.nav-section', 'a group keeps its heading above its own rows'],
        ['#page', 'the scroll viewport fills the workspace but its content must not']
    ]) {
        const declarations = ruleOf(layout, selector);
        assert.ok(declarations, `layout.css must keep a ${selector} rule`);
        assert.match(declarations, /align-content:\s*start/, reason);
    }
});

test('the heading and the panels end on the same edge', () => {
    // `#page` is the scroller and holds a scroll lane open for itself; the heading is not
    // a scroller and keeps the full width. While the gutter lived on `main`, that lane
    // came out of the panels only, so the heading rule and Refresh ended 16px past every
    // panel — a 30px left gutter against a 46px right one. The gutter therefore belongs
    // to `#page`, and the heading adds the reserved lane back on its trailing side.
    const page = ruleOf(layout, '#page');
    assert.match(page, /padding-inline:\s*var\(--gutter\)/, 'the scroller carries the gutter');
    assert.match(ruleOf(layout, 'main'), /--scrollbar:\s*\d+px/, 'the lane width is named once');
    assert.match(
        ruleOf(layout, '.page-heading'),
        /padding-inline:[^;]*var\(--scrollbar\)/,
        'the heading must add the reserved lane, or it overhangs the panels'
    );
    assert.doesNotMatch(
        ruleOf(layout, 'main'),
        /padding:[^;]*var\(--gutter\)/,
        'main must not pad horizontally as well as the scroller'
    );
});

test('the metric strip never leaves an orphan row', () => {
    // Six tiles. `auto-fit` put five on one row and one on the next at 1280, and four
    // plus two at 1024, each with the rest of the row empty. A column count that divides
    // six keeps every row full at every width the strip is overrun.
    const counts = [...pages.matchAll(/\.metric-strip\s*\{[^}]*grid-template-columns:\s*repeat\((\d+),/g)].map(
        (match) => Number(match[1])
    );
    assert.ok(counts.length >= 2, 'the strip needs explicit column counts below the six-across width');
    for (const columns of counts)
        assert.equal(6 % columns, 0, `${columns} columns leave an orphan row of six tiles`);
});
