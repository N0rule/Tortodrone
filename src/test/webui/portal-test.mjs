/**
 * The player portal presents the same knight as the console: one equipment grid with
 * the client's empty-slot icons, one item-tile inventory, and one shared theme. Those
 * choices are markup, so nothing else would notice a screen drifting apart again.
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const root = new URL('../../../', import.meta.url).pathname;
const html = readFileSync(`${root}frontend/index.html`, 'utf8');
const script = readFileSync(`${root}frontend/assets/portal/characters.js`, 'utf8');
const app = readFileSync(`${root}frontend/assets/portal/app.js`, 'utf8');
const css = readFileSync(`${root}frontend/assets/css/portal.css`, 'utf8');

test('the sign-in card carries no theme switch or client-login note', () => {
    const signIn = html.slice(html.indexOf('id="auth-view"'), html.indexOf('id="portal-shell"'));
    assert.ok(!signIn.includes('auth-theme'), 'the sign-in card has no theme button');
    assert.ok(!signIn.includes('auth-help'), 'the sign-in card has no help line');
    assert.ok(!signIn.includes('auth-footer'), 'the sign-in card has no footer block');
    assert.ok(!signIn.includes('log into the Spiral Knights client'), 'the note is gone');
    assert.ok(!app.includes('auth-theme'), 'the portal script binds no sign-in theme button');
    assert.ok(!app.includes('auth-help'), 'the portal script writes no sign-in help line');
    assert.ok(!css.includes('.auth-footer'), 'the removed footer has no styles left');
});

test('the shell keeps the theme switch for the signed-in player', () => {
    assert.match(html, /id="portal-theme"/, 'the top bar keeps its theme button');
    assert.match(app, /prefs\.subscribe\(updateThemeLabels\)/, 'its label follows a preference change');
});

test('the detail view reuses the console equipment and inventory presentation', () => {
    for (const className of ['equipment-grid', 'equipment-slot', 'empty-slot', 'locked-slot'])
        assert.ok(script.includes(`'${className}'`), className);
    assert.match(script, /symbol\('slot-' \+ name\)/, 'empty slots take the client slot icons');
    assert.match(script, /gearProgress\(item\)/, 'items show level and heat');
    assert.match(script, /'item-grid portal-inventory'/, 'inventory keeps one tile grid');
    assert.match(script, /'item-tile'/, 'inventory tiles use the console tile');
    assert.ok(script.includes('spriteSlot'), 'the equipped battle sprite joins the equipment grid');
    assert.ok(!script.includes("'inventory-card'"), 'the portal-only card layout is gone');
});
