import { el, badge } from '../ui.js';
import { spriteIcon, uiArt } from './items.js';

/* The client's appetite rule: five points, one regained every twelve minutes. The
   server sends the verdict and the point count, so both surfaces agree. */
const APPETITE_TITLE =
    'Appetite is five points that return one every twelve minutes; a Sprite can eat while it has one.';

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
    if (sprite.state.perk == null || sprite.state.perk < 0) return 'None';
    return (
        sprite.perkNames?.[sprite.perkCatalogue?.[sprite.state.perk]?.name] || 'Unknown perk'
    );
}

/** The client appetite scale: one pill per point the Sprite can still spend. */
function appetitePips(points) {
    const pips = el('span', null, 'sprite-appetite-pips');
    pips.setAttribute('role', 'img');
    pips.setAttribute('aria-label', `Appetite ${points} of 5`);
    for (let point = 0; point < 5; point++)
        pips.append(
            el('span', null, point < points ? 'sprite-appetite-pip filled' : 'sprite-appetite-pip')
        );
    return pips;
}

/** The Battle Sprite tab's appetite bar: the client's own glyph and five appetite pills. */
function appetiteBar(sprite) {
    const points = Math.max(0, Math.min(5, Number(sprite.appetitePoints) || 0)),
        box = el('div', null, 'sprite-appetite'),
        head = el('div', null, 'sprite-appetite-head'),
        track = el('div', null, 'sprite-appetite-track');
    head.append(
        el('span', 'Appetite', 'sprite-appetite-label'),
        el(
            'small',
            sprite.hungry ? 'Ready to eat' : `Next point in ${minutesUntil(sprite.appetiteReturnsAt)} min`,
            'muted'
        )
    );
    const face = uiArt('appetite');
    if (face) {
        face.className = 'sprite-appetite-face';
        track.append(face);
    }
    track.append(appetitePips(points));
    box.title = APPETITE_TITLE;
    box.append(head, track);
    return box;
}

/** Harness and perk are pet gear: the client's icon, a slot label and the name. */
function petGear(label, name, picture, empty) {
    const tile = el('div', null, 'sprite-gear-tile' + (name ? '' : ' empty-slot')),
        info = el('div', null, 'slot-info');
    if (picture) tile.append(picture);
    info.append(el('span', label, 'slot-label'), el('span', name || empty));
    tile.append(info);
    return tile;
}

/** One ability: its client icon, one upgrade path, and the two ultimate choices. */
function ability(config, skill, index) {
    const node = el('div', null, 'sprite-ability'),
        head = el('div', null, 'sprite-ability-head'),
        icon = art(config, `skill:${index}`, 'sprite-skill-icon');
    if (icon) head.append(icon);
    head.append(
        el('span', skill.name, 'sprite-skill-name'),
        badge(skill.unlocked ? 'Unlocked' : 'Locked', skill.unlocked ? 'good' : '')
    );

    // One upgrade path per ability: the client's three augments are steps along that
    // path, each with its own rank pips, not three parallel chips.
    const upgrade = el('div', null, 'sprite-upgrade'),
        path = el('div', null, 'sprite-upgrade-path');
    upgrade.append(el('span', 'Upgrades', 'sprite-upgrade-label'));
    for (const power of skill.upgrades) {
        const step = el('span', null, 'sprite-upgrade-step' + (power.rank > 0 ? ' chosen' : ''));
        step.title = `${power.name} · ${power.rank} of 3`;
        step.append(el('span', power.name, 'sprite-upgrade-name'));
        const pips = el('span', null, 'sprite-upgrade-pips');
        pips.setAttribute('role', 'img');
        pips.setAttribute('aria-label', `${power.name} ${power.rank} of 3`);
        for (let rank = 0; rank < 3; rank++)
            pips.append(
                el('span', null, rank < power.rank ? 'sprite-upgrade-pip filled' : 'sprite-upgrade-pip')
            );
        step.append(pips);
        path.append(step);
    }
    upgrade.append(path);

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

    node.append(head, upgrade, ultimates);
    return node;
}

/**
 * The equipped Battle Sprite under the gear grid: level, the client appetite bar,
 * harness and chosen perk as pet gear, and each ability with its upgrade path.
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
        harness = sprite.harness?.config || 'Iron Harness',
        perk = perkLabel(sprite);
    badges.append(badge(`Level ${sprite.displayedLevel}`));
    if (figure) facts.append(figure);
    identity.append(el('span', sprite.state.name || config.split('/').at(-1), 'sprite-name'), badges);
    facts.append(identity);

    const gear = el('div', null, 'sprite-gear');
    gear.append(
        petGear('Harness', harness, art(harness, 'harness', 'sprite-gear-icon'), 'No harness'),
        petGear(
            'Perk',
            perk === 'None' ? '' : perk,
            sprite.perkIcon ? art('perk', sprite.perkIcon, 'sprite-gear-icon') : null,
            'No perk chosen'
        )
    );

    const abilities = el('div', null, 'sprite-abilities');
    for (const [index, skill] of skillFacts(sprite).entries())
        abilities.append(ability(config, skill, index));
    node.append(facts, appetiteBar(sprite), gear, abilities);
    return node;
}
