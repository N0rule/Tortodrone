/**
 * The console's Battle Sprite editor stages every field the client reads in one draft:
 * level, nine ranks, three ultimates, the trait, the harness and which sprite is equipped.
 * These are markup and wiring choices, so nothing else would notice the editor losing a
 * field or the page forgetting to send one. The rules themselves are asserted server-side.
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const root = new URL('../../../', import.meta.url).pathname;
const editor = readFileSync(
    `${root}frontend/admin/app/assets/components/sprite-editor.js`,
    'utf8'
);
const card = readFileSync(`${root}frontend/admin/app/assets/components/sprite-card.js`, 'utf8');
const page = readFileSync(`${root}frontend/admin/app/assets/pages/knights.js`, 'utf8');
const css = readFileSync(`${root}frontend/assets/css/pages.css`, 'utf8');

test('the Battle Sprite editor stages every field the client reads', () => {
    assert.match(editor, /for \(let rank = 0; rank < 3; rank\+\+\)/, 'each skill has three ranks');
    assert.match(editor, /for \(let skill = 0; skill < 3; skill\+\+\)/, 'all three skills are listed');
    assert.match(editor, /\['0', 'None'\]/, 'a skill may keep no ultimate');
    assert.match(editor, /ultimateName\(sprite, skill, 2\)/, 'both ultimates are offered');
    assert.match(editor, /'No perk'/, 'a sprite may carry no trait');
    assert.match(editor, /filter\(\(option\) => option\.compatible\)/, 'only compatible harnesses are offered');
    assert.match(editor, /pointBudget\(rules\.pointLevels, current\)/, 'the budget is the server point table');
    assert.match(editor, /option\.disabled = option\.value !== '0' && !open/, 'closed ultimates cannot be picked');
    assert.match(editor, /api\.change\('sprite'/, 'the save sends the sprite route');
    for (const field of ['spriteId', 'level', 'powers', 'ultimates', 'perk', 'harness'])
        assert.match(editor, new RegExp(`${field}:`), `${field} is sent to the server`);
});

test('the sprites tab equips, edits and adds without leaving the roster', () => {
    assert.match(page, /api\.change\('sprite-equip'/, 'Equip writes the equipped sprite');
    assert.match(page, /editSprite\(s, fixed\(\)/, 'Edit opens the staged editor');
    assert.match(page, /addSprite\(view, fixed\(\)\)/, 'Add opens the catalogue picker');
    assert.match(editor, /'sprite-create'/, 'Add sends the create route');
    assert.match(card, /This Battle Sprite is already equipped/, 'the equipped sprite refuses a second Equip');
    assert.match(css, /\.sprite-editor-skills/, 'the editor lays the three skills out');
});
