import { icon, rarityLine, currency, spriteIcon, uiArt, effectIcon } from '../components/artwork.js';
import { symbol } from '../components/symbols.js';

function el(tag, text, className) {
    const node = document.createElement(tag);
    if (text !== undefined && text !== null) node.textContent = String(text);
    if (className) node.className = className;
    return node;
}

function formatNumber(value) {
    return new Intl.NumberFormat().format(Number(value ?? 0));
}

function formatDate(epochMillis) {
    if (!epochMillis) return '—';
    try {
        return new Date(epochMillis).toLocaleDateString(undefined, {
            year: 'numeric',
            month: 'short',
            day: 'numeric'
        });
    } catch {
        return '—';
    }
}

/** The same client heat bar the console draws under a levelling item. */
function heat(value) {
    const bar = el('div', null, 'heat'),
        fraction = Math.max(0, Math.min(1, Number(value) || 0)),
        fill = el('span', null, 'heat-fill');
    bar.setAttribute('role', 'progressbar');
    bar.setAttribute('aria-valuemin', '0');
    bar.setAttribute('aria-valuemax', '1');
    bar.setAttribute('aria-valuenow', String(fraction));
    bar.title = `${(fraction * 100).toFixed(1)}% Heat`;
    bar.setAttribute('aria-label', bar.title);
    fill.style.width = `${fraction * 100}%`;
    bar.append(fill, el('span', 'HEAT', 'heat-caption'));
    return bar;
}

/**
 * `Level N · 42.0% Heat`, or `Level N · Maximum` at the item's native cap.
 * The portal receives one-based levels, so this mirrors the console's
 * `gearProgress` without its zero-based offset.
 */
function gearProgress(item) {
    const node = el('div', null, 'gear-progress');
    const max = Number(item.levels) > 0 && Number(item.level) >= Number(item.levels);
    node.append(
        el(
            'small',
            max
                ? `Level ${item.level} · Maximum`
                : `Level ${item.level} · ${(Number(item.heatProgress) * 100).toFixed(1)}% Heat`,
            max ? 'max-level' : ''
        )
    );
    if (!max) {
        const bar = heat(item.heatProgress);
        bar.setAttribute('aria-label', 'Heat to next level');
        node.append(bar);
    }
    return node;
}

/** The client's own outline for a slot with nothing equipped. */
function slotIcon(slot) {
    const name =
        slot >= 6 && slot <= 9
            ? 'weapon'
            : slot === 0
              ? 'helmet'
              : slot === 1
                ? 'armor'
                : slot === 2
                  ? 'shield'
                  : slot === 10 || slot === 11
                    ? 'trinket'
                    : 'costume';
    const node = symbol('slot-' + name);
    if (node) node.classList.add('slot-icon');
    return node;
}

/**
 * Render the 3-slot character select row.
 * Filled cards open the read-only detail view; Delete sits cleanly below each filled card.
 */
export function renderCharacterRow(data, { onSelect, onDelete }) {
    const maxSlots = Math.max(1, Number(data?.maxSlots) || 3);
    const list = Array.isArray(data?.characters) ? data.characters : [];
    const row = el('div', null, 'character-row');

    for (let i = 0; i < maxSlots; i++) {
        const slotWrap = el('div', null, 'character-slot');
        const knight = list[i] || null;
        if (!knight) {
            const empty = el('div', null, 'character-card empty');
            empty.append(
                el('span', `Slot ${i + 1}`, 'character-slot-tag'),
                el('strong', 'Empty knight slot'),
                el('p', 'Create a knight in the Spiral Knights client to fill this slot.', 'muted')
            );
            slotWrap.append(empty);
            row.append(slotWrap);
            continue;
        }

        const card = el('button', null, 'character-card');
        card.type = 'button';
        card.setAttribute('aria-label', `Inspect knight ${knight.name}`);
        card.onclick = () => onSelect(knight);

        const head = el('div', null, 'character-card-head');
        head.append(el('span', `Slot ${i + 1}`, 'character-slot-tag'));
        if (knight.online) {
            head.append(el('span', 'Online', 'status online'));
        } else {
            head.append(el('span', 'Offline', 'status'));
        }
        card.append(head);

        const identity = el('div', null, 'character-identity');
        identity.append(el('h2', knight.name, 'character-name'));
        const meta = el('div', null, 'character-meta');
        meta.append(el('span', `Rank ${knight.rank}-${knight.subrank}`, 'badge gold'));
        if (Number(knight.prestige) > 0) {
            meta.append(el('span', `${formatNumber(knight.prestige)} prestige`));
        }
        identity.append(meta);
        card.append(identity);

        const equipped = Array.isArray(knight.equipped) ? knight.equipped : [];
        if (equipped.length > 0) {
            const gear = el('div', null, 'character-gear');
            gear.setAttribute('aria-label', 'Equipped gear');
            for (const item of equipped.slice(0, 8)) {
                const cell = el('div', null, 'character-gear-item');
                cell.title = `${item.slotName}: ${item.name}`;
                cell.append(icon(item.config), el('span', item.slotName, 'character-gear-slot'));
                gear.append(cell);
            }
            card.append(gear);
        } else {
            card.append(el('p', 'No equipped gear yet.', 'character-gear-empty'));
        }

        const foot = el('div', null, 'character-card-foot');
        foot.append(
            el('span', `Created ${formatDate(knight.createdAt)}`),
            el('span', 'Inspect equipment & inventory →')
        );
        card.append(foot);

        const actions = el('div', null, 'character-slot-actions');
        const del = el('button', 'Delete knight', 'danger sm');
        del.type = 'button';
        del.onclick = () => onDelete(knight);
        actions.append(del);

        slotWrap.append(card, actions);
        row.append(slotWrap);
    }

    return row;
}

/** The knight's identity line and wallet, laid out exactly like the console's header. */
function knightHeader(detail) {
    const header = el('section', null, 'knight-header');
    const identity = el('div', null, 'knight-identity');
    identity.append(el('h2', detail.name, 'knight-name'));

    const badges = el('div', null, 'badges');
    const guild = el('span', null, 'badge guild-badge');
    const crest = detail.guild ? symbol('guilds') : null;
    if (crest) {
        crest.classList.add('badge-icon');
        guild.append(crest);
    }
    guild.append(el('span', detail.guild || 'No guild'));
    badges.append(
        el('span', `Rank ${detail.rank}-${detail.subrank}`, 'badge'),
        el(
            'span',
            detail.online ? 'Online' : 'Offline',
            detail.online ? 'status online' : 'status'
        ),
        guild
    );
    identity.append(badges);

    const created = el('div', null, 'knight-account');
    created.append(el('span', 'Created'), el('span', formatDate(detail.createdAt)));
    identity.append(created);

    const wallet = el('div', null, 'knight-wallet');
    for (const [kind, label, value] of [
        ['crowns', 'Crowns', detail.crowns],
        ['energy', 'Energy', detail.energy],
        ['prestige', 'Prestige', detail.prestige]
    ]) {
        const figure = el('div', null, 'portal-wallet-figure');
        figure.append(currency(kind, value), el('small', label));
        wallet.append(figure);
    }

    header.append(identity, wallet);
    return header;
}

/** One equipment cell, with the console's empty and locked states. */
function equipmentSlot(slot) {
    const card = el('div', null, 'equipment-slot');
    card.classList.toggle('empty-slot', !slot.item);
    card.classList.toggle('locked-slot', !slot.unlocked);
    const info = el('div', null, 'slot-info');
    info.append(
        el('span', slot.slotName + (!slot.unlocked ? ' · Locked' : ''), 'slot-label')
    );

    if (slot.item) {
        const item = slot.item;
        info.append(el('span', item.name));
        if (item.progression) info.append(gearProgress(item));
        if (item.variants?.length) {
            const variants = el('div', null, 'badges');
            for (const variant of item.variants) variants.append(el('span', variant, 'uv'));
            info.append(variants);
        }
        if (item.bound) info.append(el('small', 'Bound'));
        card.append(icon(item.config), info);
    } else {
        info.append(el('span', slot.unlocked ? 'Available slot' : 'Slot upgrade required'));
        card.append(slotIcon(slot.slot) || el('span'), info);
    }
    return card;
}

/** Client art for one ability, harness or ultimate; a key the pack lacks yields nothing. */
function spriteArt(config, key, className) {
    const node = spriteIcon(config, key);
    if (!node.firstElementChild) return null;
    node.classList.add(className);
    return node;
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

/** The Battle Sprite tab's appetite scale: the client glyph, five pills and the verdict. */
function appetiteBar(sprite) {
    const points = Math.max(0, Math.min(5, Number(sprite.appetitePoints) || 0)),
        box = el('div', null, 'sprite-appetite'),
        track = el('div', null, 'sprite-appetite-track'),
        minutes = Math.max(
            1,
            Math.ceil((Number(sprite.appetiteReturnsAt) - Date.now()) / 60000)
        );
    const face = uiArt('appetite');
    if (face) {
        face.className = 'sprite-appetite-face';
        face.setAttribute('aria-hidden', 'true');
        track.append(face);
    }
    track.append(appetitePips(points));
    box.append(
        track,
        el(
            'small',
            sprite.appetite ? 'Ready to eat' : `Next point in ${minutes} min`,
            'muted sprite-appetite-note'
        )
    );
    box.title = `${points} of 5 appetite points. A Battle Sprite regains one point every twelve minutes and can eat while it has one.`;
    return box;
}

/** Harness and perk are pet gear: the client's icon, a slot label and the name. */
function petGear(label, name, art, empty) {
    const tile = el('div', null, 'sprite-gear-tile' + (name ? '' : ' empty-slot')),
        info = el('div', null, 'slot-info');
    if (art) tile.append(art);
    info.append(el('span', label, 'slot-label'), el('span', name || empty));
    tile.append(info);
    return tile;
}

/** One ability: its client icon, one upgrade path, and the two ultimate choices. */
function spriteAbility(config, skill, index) {
    const card = el('div', null, 'sprite-ability');
    const head = el('div', null, 'sprite-ability-head');
    const icon = spriteArt(config, `skill:${index}`, 'sprite-skill-icon');
    if (icon) head.append(icon);
    head.append(
        el('span', skill.name, 'sprite-skill-name'),
        el('span', skill.unlocked ? 'Unlocked' : 'Locked', skill.unlocked ? 'badge good' : 'badge')
    );

    // One upgrade path per ability: the client's three augments are steps along the
    // path, each with its own rank pips, rather than three parallel chips.
    const upgrade = el('div', null, 'sprite-upgrade'),
        path = el('div', null, 'sprite-upgrade-path');
    upgrade.append(el('span', 'Upgrades', 'sprite-upgrade-label'));
    for (const power of skill.upgrades || []) {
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
    for (const [choice, ultimate] of (skill.ultimates || []).entries()) {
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
        const picture = spriteArt(config, `skill:${index}:ultimate:${choice}`, 'sprite-ultimate-icon');
        if (picture) chip.append(picture);
        chip.append(el('span', ultimate.name));
        ultimates.append(chip);
    }

    card.append(head, upgrade, ultimates);
    return card;
}

/**
 * The equipped Battle Sprite under the gear grid: level, the client appetite bar,
 * harness and chosen perk as pet gear, and each ability with its upgrade path.
 */
function spriteLoadout(detail) {
    const node = el('section', null, 'panel sprite-loadout');
    const heading = el('div', null, 'panel-heading');
    heading.append(el('h2', 'Battle Sprite'), el('span', 'Equipped', 'muted'));
    node.append(heading);

    const sprite = (detail.sprites || []).find((row) => row.equipped);
    if (!sprite) {
        node.append(el('p', 'No Battle Sprite equipped.', 'muted'));
        return node;
    }

    const facts = el('div', null, 'sprite-facts');
    const figure = spriteArt(sprite.config, sprite.iconTier || 1, 'sprite-figure');
    if (figure) facts.append(figure);
    const identity = el('div', null, 'sprite-identity');
    const title = el('div', null, 'sprite-name-row');
    title.append(el('span', sprite.name, 'sprite-name'), el('span', `Level ${sprite.level}`, 'badge'));
    identity.append(title, appetiteBar(sprite));
    facts.append(identity);

    const gear = el('div', null, 'sprite-gear');
    gear.append(
        petGear(
            'Harness',
            sprite.harness,
            sprite.harness ? spriteArt(sprite.harness, 'harness', 'sprite-gear-icon') : null,
            'No harness'
        ),
        petGear(
            'Perk',
            sprite.perk,
            sprite.perkIcon ? spriteArt('perk', sprite.perkIcon, 'sprite-gear-icon') : null,
            'No perk chosen'
        )
    );

    const abilities = el('div', null, 'sprite-abilities');
    for (const [index, skill] of (sprite.skills || []).entries())
        abilities.append(spriteAbility(sprite.config, skill, index));
    node.append(facts, gear, abilities);
    return node;
}

/** The rarity is a row of every tile, filled or blank, so the count, heat and binding
    lines sit at the same height across the grid, as on the console. */
function rarityRow(rarity) {
    if (rarity) return rarity;
    const blank = el('small', '\u00a0', 'item-rarity is-empty');
    blank.setAttribute('aria-hidden', 'true');
    return blank;
}

/** The console's Unique Variant row, built from the portal's display labels. */
function variantRows(variants) {
    const node = el('div', null, 'variant-effects');
    for (const label of variants) {
        const row = el('div', null, 'variant-effect'),
            copy = el('span', null, 'effect-copy'),
            split = label.lastIndexOf(': '),
            mark = effectIcon('variant'),
            art = mark ? el('span', null, 'effect-mark') : null;
        row.dataset.status = 'variant';
        copy.append(el('span', split < 0 ? label : label.slice(0, split + 1), 'effect-name'));
        if (split >= 0) copy.append(el('small', label.slice(split + 2), 'effect-strength'));
        row.append(copy);
        if (art) {
            art.append(mark);
            row.append(art);
        }
        node.append(row);
    }
    return node;
}

/** One inventory cell in the console's item-tile language: art, name, rarity, count,
    progression and binding, in the console's order so both surfaces line up. */
function inventoryTile(item) {
    const tile = el('div', null, 'item-tile');
    tile.append(icon(item.config), el('span', item.name, 'item-name'));
    tile.append(rarityRow(rarityLine(item.rarity)));
    tile.append(
        el(
            'small',
            `×${formatNumber(item.count)}${item.equippedSlotName ? ' · Equipped' : ''}`
        )
    );
    if (item.progression) tile.append(gearProgress(item));
    if (item.bound) tile.append(el('small', 'Bound'));
    if (item.variants?.length) tile.append(variantRows(item.variants));
    return tile;
}

/**
 * Render the read-only character inspection view:
 * header + wallet, current equipment, saved loadouts, and searchable inventory.
 */
export function renderCharacterDetail(detail) {
    const root = el('div', null, 'stack');

    root.append(knightHeader(detail));

    // Equipped gear, including the deployed battle sprite, in the console's grid.
    const eqPanel = el('section', null, 'panel');
    const eqHead = el('div', null, 'panel-heading');
    eqHead.append(el('h2', 'Equipped gear'));
    const equippedCount = (detail.equipment || []).filter((slot) => slot.item).length;
    eqHead.append(el('span', `${equippedCount} equipped`, 'muted'));
    eqPanel.append(eqHead);

    const eqGrid = el('div', null, 'equipment-grid');
    for (const slot of detail.equipment || []) eqGrid.append(equipmentSlot(slot));
    eqPanel.append(eqGrid);
    root.append(eqPanel, spriteLoadout(detail));

    // Saved loadouts panel
    const loadoutsPanel = el('section', null, 'panel');
    const loadoutsHead = el('div', null, 'panel-heading');
    const loadouts = Array.isArray(detail.loadouts) ? detail.loadouts : [];
    loadoutsHead.append(
        el('h2', 'Saved loadouts'),
        el('span', `${loadouts.length} saved`, 'muted')
    );
    loadoutsPanel.append(loadoutsHead);

    if (loadouts.length === 0) {
        loadoutsPanel.append(el('p', 'No saved loadouts on this knight.', 'muted'));
    } else {
        const lGrid = el('div', null, 'loadout-grid');
        for (const loadout of loadouts) {
            const card = el('article', null, 'loadout-card');
            const head = el('div', null, 'loadout-head');
            head.append(el('strong', loadout.name));
            if (loadout.pvp) head.append(el('span', 'PvP', 'badge cyan'));
            card.append(head);

            if (loadout.sprite) {
                const companion = el('div', null, 'loadout-chip');
                if (loadout.spriteConfig) {
                    companion.append(spriteIcon(loadout.spriteConfig, loadout.spriteIconTier || 1));
                }
                companion.append(el('span', `Sprite: ${loadout.sprite}`));
                card.append(companion);
            }

            if (loadout.items?.length) {
                const chips = el('div', null, 'loadout-items');
                for (const item of loadout.items) {
                    const chip = el('span', null, 'loadout-chip');
                    chip.title = `${item.slotName}: ${item.name}`;
                    chip.append(icon(item.config), el('span', item.name));
                    chips.append(chip);
                }
                card.append(chips);
            } else {
                card.append(el('small', 'No equipped items recorded in this loadout.', 'muted'));
            }
            lGrid.append(card);
        }
        loadoutsPanel.append(lGrid);
    }
    root.append(loadoutsPanel);

    // Read-only inventory panel with search & category filter, one page of tiles.
    const invPanel = el('section', null, 'panel');
    const items = Array.isArray(detail.inventory) ? detail.inventory : [];
    const invHead = el('div', null, 'panel-heading');
    const invCount = el('span', `${items.length} items`, 'muted');
    invHead.append(el('h2', 'Inventory'), invCount);
    invPanel.append(invHead);

    const categories = [
        ...new Set(items.map((item) => item.category).filter((c) => typeof c === 'string' && c))
    ].sort();

    const controls = el('div', null, 'toolbar table-tools');
    const search = el('input');
    search.type = 'search';
    search.placeholder = 'Filter inventory by name…';
    search.setAttribute('aria-label', 'Filter inventory');
    controls.append(search);

    const categorySelect = el('select');
    categorySelect.setAttribute('aria-label', 'Filter by category');
    const allOpt = el('option', 'All categories');
    allOpt.value = '';
    categorySelect.append(allOpt);
    for (const cat of categories) {
        const opt = el('option', cat);
        opt.value = cat;
        categorySelect.append(opt);
    }
    controls.append(categorySelect);
    invPanel.append(controls);

    const invGrid = el('div', null, 'item-grid portal-inventory inventory-grid');
    invPanel.append(invGrid);

    function renderInventory() {
        const q = search.value.trim().toLowerCase();
        const cat = categorySelect.value;
        const filtered = items.filter((item) => {
            if (cat && item.category !== cat) return false;
            if (!q) return true;
            return (
                item.name.toLowerCase().includes(q) ||
                (item.category || '').toLowerCase().includes(q) ||
                (item.variants || []).some((v) => v.toLowerCase().includes(q))
            );
        });
        invCount.textContent =
            filtered.length === items.length
                ? `${items.length} items`
                : `${filtered.length} of ${items.length} items`;
        invGrid.replaceChildren();
        if (filtered.length === 0) {
            invGrid.append(
                el(
                    'p',
                    items.length === 0
                        ? 'This knight has no items in inventory.'
                        : 'No inventory items match the current filter.',
                    'muted'
                )
            );
            return;
        }
        for (const item of filtered) invGrid.append(inventoryTile(item));
    }

    search.oninput = renderInventory;
    categorySelect.onchange = renderInventory;
    renderInventory();

    root.append(invPanel);
    return root;
}
