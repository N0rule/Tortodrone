import { el, badge } from '../ui.js';
import { spriteIcon } from './items.js';

/* The client's appetite rule: a Sprite eats again twelve minutes after it last ate.
   The server sends the verdict, so both surfaces agree on when it is hungry. */
const APPETITE_TITLE = 'A Battle Sprite becomes hungry again twelve minutes after it last ate.';

function minutesUntil(epoch) {
    return Math.max(1, Math.ceil((Number(epoch) - Date.now()) / 60000));
}

/** Client art, marked with the caller's size class. A key the pack lacks yields nothing. */
function art(config, key, className) {
    const node = spriteIcon(config, key);
    if (!node.firstElementChild) return null;
    node.classList.add(className);
    return node;
}

/** The ability, upgrade and ultimate names the client prints, with fallbacks for a thin pack. */
function skillFacts(sprite) {
    const shown = sprite.display?.skills || [],
        count = Math.max(shown.length, Math.min(3, sprite.definition?.skills?.length ?? 0)),
        skills = [];
    for (let index = 0; index < count; index++) {
        const definition = shown[index] || {},
            upgrades = (definition.upgrades || ['Upgrade 1', 'Upgrade 2', 'Upgrade 3']).map(
                (name, rank) => ({
                    name,
                    rank: sprite.state.powers[index * 3 + rank] || 0
                })
            ),
            ultimates = (definition.ultimates || ['Ultimate A', 'Ultimate B']).map(
                (name, choice) => ({
                    name,
                    unlocked: Boolean(sprite.ultimate?.[index]),
                    selected: sprite.state.ultimates?.[index] === choice + 1
                })
            );
        skills.push({
            name: definition.name || `Skill ${index + 1}`,
            unlocked: Boolean(sprite.unlocked?.[index]),
            upgrades,
            ultimates
        });
    }
    return skills;
}

function perkLabel(sprite) {
    if (sprite.state.perk == null) return 'None';
    return (
        sprite.perkNames?.[sprite.perkCatalogue?.[sprite.state.perk]?.name] || 'Unknown perk'
    );
}

function ability(config, skill, index) {
    const node = el('div', null, 'sprite-ability'),
        head = el('div', null, 'sprite-ability-head'),
        icon = art(config, `skill:${index}`, 'sprite-skill-icon');
    if (icon) head.append(icon);
    head.append(
        el('span', skill.name, 'sprite-skill-name'),
        badge(skill.unlocked ? 'Unlocked' : 'Locked', skill.unlocked ? 'good' : '')
    );

    const powers = el('div', null, 'sprite-powers');
    for (const [rank, power] of skill.upgrades.entries()) {
        const chip = el('span', null, 'sprite-power' + (power.rank > 0 ? ' chosen' : ''));
        chip.title = `${power.name} · ${power.rank} of 3`;
        const picture = art(config, `skill:${index}:power:${rank}`, 'sprite-power-icon');
        if (picture) chip.append(picture);
        chip.append(
            el('span', power.name, 'sprite-power-name'),
            el('small', `${power.rank}/3`)
        );
        powers.append(chip);
    }

    const ultimates = el('div', null, 'sprite-ultimates');
    for (const [choice, ultimate] of skill.ultimates.entries()) {
        const chip = el(
            'span',
            null,
            ['sprite-ultimate', !ultimate.unlocked && 'locked', ultimate.selected && 'selected']
                .filter(Boolean)
                .join(' ')
        );
        chip.title = `${ultimate.name}${
            !ultimate.unlocked ? ' · Locked' : ultimate.selected ? ' · Selected' : ''
        }`;
        const picture = art(config, `skill:${index}:ultimate:${choice}`, 'sprite-ultimate-icon');
        if (picture) chip.append(picture);
        chip.append(el('span', ultimate.name));
        ultimates.append(chip);
    }

    node.append(head, powers, ultimates);
    return node;
}

/**
 * The equipped Battle Sprite under the gear grid: appetite, level and tier, harness,
 * chosen perk, and each ability with the client's upgrade and ultimate icons.
 */
export function spriteLoadout(sprite) {
    const node = el('section', null, 'panel sprite-loadout'),
        heading = el('div', null, 'panel-heading');
    heading.append(el('h2', 'Battle Sprite'), el('span', 'Equipped', 'muted'));
    node.append(heading);
    if (!sprite) {
        node.append(el('p', 'No Battle Sprite equipped.', 'muted'));
        return node;
    }

    const config = sprite.state.config,
        facts = el('div', null, 'sprite-facts'),
        identity = el('div', null, 'sprite-identity'),
        badges = el('div', null, 'badges'),
        figure = art(config, sprite.iconTier, 'sprite-figure'),
        appetite = badge(
            sprite.hungry ? 'Appetite ready' : `Appetite in ${minutesUntil(sprite.appetiteReturnsAt)} min`,
            sprite.hungry ? 'good' : ''
        );
    appetite.title = APPETITE_TITLE;
    badges.append(
        badge(`Level ${sprite.displayedLevel}`),
        appetite,
        badge(`Harness: ${sprite.harness?.config || 'Iron Harness'}`),
        badge(`Perk: ${perkLabel(sprite)}`)
    );
    if (figure) facts.append(figure);
    identity.append(el('span', sprite.state.name || config.split('/').at(-1), 'sprite-name'), badges);
    facts.append(identity);

    const abilities = el('div', null, 'sprite-abilities');
    for (const [index, skill] of skillFacts(sprite).entries())
        abilities.append(ability(config, skill, index));
    node.append(facts, abilities);
    return node;
}
