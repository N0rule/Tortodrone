import { api } from '../api.js';
import { el, input, select, label, badge, text } from '../ui.js';
import { openDialog, edit, field } from './dialog.js';
import { spriteIcon } from './items.js';

/* The archive's point table and ultimate gates come with the knight view, so the draft's
   budget is the server's own arithmetic instead of a second copy of the constants. */
function pointBudget(levels, level) {
    return (levels || []).filter((at) => at <= level).length;
}

function skillName(sprite, index) {
    return sprite.display?.skills?.[index]?.name || `Skill ${index + 1}`;
}

function upgradeName(sprite, skill, rank) {
    return sprite.display?.skills?.[skill]?.upgrades?.[rank] || `Upgrade ${skill + 1}.${rank + 1}`;
}

function ultimateName(sprite, skill, choice) {
    if (choice === 0) return 'None';
    return sprite.display?.skills?.[skill]?.ultimates?.[choice - 1] || `Ultimate ${choice === 1 ? 'A' : 'B'}`;
}

function perkLabel(sprite, index) {
    const perk = sprite.perkCatalogue?.[index];
    return (perk && sprite.perkNames?.[perk.name]) || perk?.name || `Perk ${index + 1}`;
}

/**
 * The console's Battle Sprite editor. The stock GM commands change one field per call and
 * skip the rules the client reads; this dialog stages the level, the nine ranks, each
 * skill's ultimate, the trait and the harness together, shows the point budget as ranks
 * move, and the server validates the same rules once on save.
 */
export function editSprite(sprite, fixed, rules = {}) {
    const powers = [...sprite.state.powers],
        ultimates = [...sprite.state.ultimates];
    const level = input('Sprite level', sprite.state.level + 1, 'number', {
            min: 1,
            max: 100,
            step: 1,
            required: true
        }),
        levelSlider = input('Sprite level slider', level.value, 'range', {
            min: 1,
            max: 100,
            step: 1
        }),
        budget = el('div', null, 'sprite-editor-budget'),
        harness = select(
            'Harness',
            [
                ['', 'Default (Iron Harness)'],
                ...(sprite.harnesses || [])
                    .filter((option) => option.compatible)
                    .map((option) => [
                        option.config,
                        option.config + (option.owned ? '' : ' · grants it')
                    ])
            ],
            sprite.state.harness === 0 ? '' : sprite.harness?.config || ''
        ),
        perk = select(
            'Trait',
            [
                ['', 'No perk'],
                ...(sprite.perkCatalogue || []).map((entry, index) => [
                    String(index),
                    perkLabel(sprite, index) + (sprite.perkUnlocked?.[index] ? '' : ' · grants it')
                ])
            ],
            sprite.state.perk == null ? '' : String(sprite.state.perk)
        ),
        ranks = [],
        ultimateSelects = [],
        skills = el('div', null, 'sprite-editor-skills');

    const form = el('div', null, 'sprite-editor stack'),
        top = el('div', null, 'sprite-editor-top'),
        levelGroup = el('div', null, 'sprite-editor-group'),
        levelHead = el('div', null, 'sprite-editor-group-head'),
        levelOut = el('output');
    levelHead.append(el('span', 'Level'), level);
    levelGroup.append(levelHead, levelSlider, levelOut);
    top.append(levelGroup, budget);
    form.append(top);

    const gear = el('div', null, 'sprite-editor-gear');
    gear.append(label('Harness', harness), label('Trait', perk));
    form.append(gear);

    for (let skill = 0; skill < 3; skill++) {
        const card = el('section', null, 'sprite-editor-skill'),
            head = el('div', null, 'sprite-editor-skill-head');
        const icon = spriteIcon(sprite.state.config, `skill:${skill}`);
        if (icon.firstElementChild) head.append(icon);
        head.append(el('strong', skillName(sprite, skill)), badge('', ''));
        card.append(head);

        const list = el('div', null, 'sprite-editor-ranks');
        for (let rank = 0; rank < 3; rank++) {
            const choice = select(upgradeName(sprite, skill, rank), [
                ['0', '0'],
                ['1', '1'],
                ['2', '2'],
                ['3', '3']
            ]);
            choice.value = String(powers[skill * 3 + rank]);
            choice.addEventListener('change', () => {
                powers[skill * 3 + rank] = Number(choice.value);
                sync();
            });
            ranks.push(choice);
            const row = el('label', null, 'sprite-editor-rank');
            row.append(el('span', upgradeName(sprite, skill, rank)), choice);
            list.append(row);
        }
        card.append(list);

        const ultimate = select('Ultimate', [
            ['0', 'None'],
            ['1', ultimateName(sprite, skill, 1)],
            ['2', ultimateName(sprite, skill, 2)]
        ]);
        ultimate.value = String(ultimates[skill]);
        ultimate.addEventListener('change', () => {
            ultimates[skill] = Number(ultimate.value);
            sync();
        });
        ultimateSelects.push(ultimate);
        const ultimateRow = label('Ultimate', ultimate);
        ultimateRow.classList.add('sprite-editor-ultimate');
        card.append(ultimateRow);
        skills.append(card);
    }
    form.append(skills);
    form.append(
        el(
            'p',
            'Ultimates open at level 90, 95 and 100. Choosing a perk grants it to this Battle Sprite; the audit trail records it.',
            'muted small'
        )
    );

    function sync() {
        const current = Math.max(0, Math.min(99, Number(level.value) - 1));
        const budgetNow = pointBudget(rules.pointLevels, current);
        const spent = powers.reduce((sum, rank) => sum + rank, 0);
        levelOut.textContent = `Level ${current + 1}`;
        budget.classList.toggle('over', spent > budgetNow);
        budget.replaceChildren(
            el('span', 'Skill points', 'sprite-editor-budget-label'),
            el('strong', `${spent} / ${budgetNow}`),
            el(
                'small',
                spent > budgetNow ? 'Over this level’s budget' : `${budgetNow - spent} left`,
                'muted'
            )
        );
        for (let skill = 0; skill < 3; skill++) {
            const opens = rules.ultimateLevels?.[skill] ?? 99;
            const open = current >= opens,
                chosen = Number(ultimateSelects[skill].value);
            for (const option of ultimateSelects[skill].options)
                option.disabled = option.value !== '0' && !open;
            if (!open && chosen !== 0) {
                ultimates[skill] = 0;
                ultimateSelects[skill].value = '0';
            }
            ultimateSelects[skill].disabled = !open;
            ultimateSelects[skill].title = open
                ? ''
                : `This skill’s ultimate opens at level ${opens + 1}.`;
            const state = skills.children[skill].querySelector('.sprite-editor-skill-head .badge');
            text(state, open ? 'Ultimate open' : `Level ${opens + 1} for ultimate`);
            state.className = 'badge' + (open ? ' good' : '');
            for (let rank = 0; rank < 3; rank++) {
                // The remaining budget is what an operator may still add to this rank:
                // the other ranks' current spend is already subtracted.
                // A draft that is already over budget can still be repaired: the current
                // value and anything below it stay selectable, and only a rise past the
                // remaining room is refused.
                const control = ranks[skill * 3 + rank],
                    room = budgetNow - spent + Number(control.value);
                for (const option of control.options)
                    option.disabled = Number(option.value) > Math.max(room, Number(control.value));
            }
        }
    }

    level.addEventListener('input', () => {
        levelSlider.value = level.value;
        sync();
    });
    levelSlider.addEventListener('input', () => {
        level.value = levelSlider.value;
        sync();
    });
    sync();

    const snapshot = () =>
        JSON.stringify([
            Math.max(0, Math.min(99, Number(level.value) - 1)),
            powers,
            ultimates,
            perk.value,
            harness.value
        ]);
    const initial = snapshot();

    openDialog({
        title: `Battle Sprite · ${sprite.state.name || sprite.state.config}`,
        content: form,
        description: 'Level, upgrade ranks, ultimate, trait and harness for this Battle Sprite.',
        submit: 'Save Battle Sprite',
        revision: fixed.revision,
        target: fixed.worldId,
        isDirty: () => snapshot() !== initial,
        onSubmit: () =>
            api.change('sprite', {
                ...fixed,
                spriteId: sprite.state.id,
                level: Math.max(0, Math.min(99, Number(level.value) - 1)),
                powers: powers.join(','),
                ultimates: ultimates.join(','),
                perk: perk.value,
                harness: harness.value
            })
    });
}

/** Adds a catalog Battle Sprite the knight does not own yet, so it can be equipped here. */
export function addSprite(view, fixed) {
    const owned = new Set(view.sprites.map((s) => s.state.config));
    const choices = (view.spriteDefinitions || []).filter((config) => !owned.has(config));
    if (!choices.length) return false;
    edit(
        'Add Battle Sprite',
        'sprite-create',
        [
            field(
                'config',
                'Battle Sprite',
                choices[0],
                'text',
                choices.map((config) => [config, config])
            )
        ],
        fixed,
        'Adds the sprite to this knight’s roster; it keeps its own level, ranks and trait.'
    );
    return true;
}
