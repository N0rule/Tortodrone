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
    assert.ok(!script.includes('spriteSlot'), 'the gear grid keeps its twelve slots');
    assert.ok(!script.includes("'inventory-card'"), 'the portal-only card layout is gone');
});

test('the header leaves the rank plain and the Sprite to its own card', () => {
    assert.ok(
        script.includes("`Rank ${detail.rank}-${detail.subrank}`, 'badge'"),
        'the rank reads as a plain badge, not a gold block'
    );
    assert.ok(!script.includes('portal-sprites'), 'the header carries no Sprite chips');
    assert.ok(!css.includes('.portal-sprite'), 'the removed chips have no styles left');
});

test('the equipped Sprite card shows appetite, harness, perk and every ability icon', () => {
    const portal = script.slice(script.indexOf('function spriteAbility'));
    assert.match(portal, /panel sprite-loadout/, 'the card is its own panel');
    assert.match(portal, /Appetite ready/, 'a hungry Sprite says it can eat');
    assert.match(portal, /Appetite in /, 'a full Sprite says when it eats next');
    assert.match(portal, /Harness: /, 'the equipped harness is named');
    assert.match(portal, /Perk: /, 'the selected perk is named');
    assert.match(portal, /`skill:\$\{index\}`/, 'abilities take the client skill icon');
    assert.match(portal, /`skill:\$\{index\}:power:\$\{rank\}`/, 'upgrade ranks take their icons');
    assert.match(
        portal,
        /`skill:\$\{index\}:ultimate:\$\{choice\}`/,
        'ultimate choices take their icons'
    );
    assert.match(script, /root\.append\(eqPanel, spriteLoadout\(detail\)\)/, 'the card sits below gear');

    const admin = readFileSync(`${root}frontend/admin/app/assets/pages/knights.js`, 'utf8');
    const component = readFileSync(
        `${root}frontend/admin/app/assets/components/sprite-loadout.js`,
        'utf8'
    );
    assert.match(admin, /spriteLoadout\(equipped \|\| null\)/, 'the console draws the same card');
    assert.match(admin, /panel\('Equipped gear', grid\), spriteHost/, 'the Sprite is its own section');
    assert.match(admin, /spriteHost = el/, 'the console Sprite section is not a gear cell');
    assert.ok(!admin.includes('spriteSlot'), 'the console grid holds only gear');
    for (const className of ['sprite-loadout', 'sprite-ability', 'sprite-power', 'sprite-ultimate'])
        assert.ok(component.includes(className), `console card keeps ${className}`);
    assert.match(component, /sprite\.hungry/, 'the console card reads the server appetite verdict');
    assert.match(component, /skillFacts\(sprite\)/, 'the console card lists every ability');
});
