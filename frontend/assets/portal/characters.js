import { icon, rarityLine, currency, spriteIcon } from '../components/artwork.js';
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

/** The same heat bar the console draws under a levelling item. */
function heat(value) {
    const bar = el('progress', null, 'heat');
    const fraction = Number(value) || 0;
    bar.max = 1;
    bar.value = fraction;
    bar.title = `${(fraction * 100).toFixed(1)}% Heat`;
    bar.setAttribute('aria-label', bar.title);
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
    badges.append(
        el('span', `Rank ${detail.rank}-${detail.subrank}`, 'badge'),
        el(
            'span',
            detail.online ? 'Online' : 'Offline',
            detail.online ? 'status online' : 'status'
        ),
        el('span', detail.guild || 'No guild', 'badge')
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

/** The equipped battle sprite, presented as one more cell of the gear grid. */
function spriteSlot(sprites) {
    const card = el('div', null, 'equipment-slot sprite-slot');
    const info = el('div', null, 'slot-info');
    info.append(el('span', 'Battle Sprite', 'slot-label'));
    const equipped = (sprites || []).find((sprite) => sprite.equipped);
    if (equipped) {
        info.append(el('span', equipped.name));
        const progress = el('div', null, 'gear-progress');
        progress.append(
            el(
                'small',
                `Level ${equipped.level} · ${(Number(equipped.heat) * 100).toFixed(1)}% Heat`
            )
        );
        const bar = heat(equipped.heat);
        bar.setAttribute('aria-label', 'Sprite heat to next level');
        progress.append(bar);
        info.append(progress, el('small', 'Equipped'));
        card.append(spriteIcon(equipped.config, equipped.iconTier || 1), info);
    } else {
        card.classList.add('empty-slot');
        info.append(el('span', 'No battle sprite equipped'));
        const node = symbol('sprites');
        if (node) node.classList.add('slot-icon');
        card.append(node || el('span'), info);
    }
    return card;
}

/** Client art for one ability, upgrade or ultimate; a key the pack lacks yields nothing. */
function spriteArt(config, key, className) {
    const node = spriteIcon(config, key);
    if (!node.firstElementChild) return null;
    node.classList.add(className);
    return node;
}

/** One ability with its icon, bought upgrade ranks and the two ultimate choices. */
function spriteAbility(config, skill, index) {
    const card = el('div', null, 'sprite-ability');
    const head = el('div', null, 'sprite-ability-head');
    const icon = spriteArt(config, `skill:${index}`, 'sprite-skill-icon');
    if (icon) head.append(icon);
    head.append(
        el('span', skill.name, 'sprite-skill-name'),
        el('span', skill.unlocked ? 'Unlocked' : 'Locked', skill.unlocked ? 'badge good' : 'badge')
    );

    const powers = el('div', null, 'sprite-powers');
    for (const [rank, power] of (skill.upgrades || []).entries()) {
        const chip = el('span', null, 'sprite-power' + (power.rank > 0 ? ' chosen' : ''));
        chip.title = `${power.name} · ${power.rank} of 3`;
        const picture = spriteArt(config, `skill:${index}:power:${rank}`, 'sprite-power-icon');
        if (picture) chip.append(picture);
        chip.append(
            el('span', power.name, 'sprite-power-name'),
            el('small', `${power.rank}/3`)
        );
        powers.append(chip);
    }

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

    card.append(head, powers, ultimates);
    return card;
}

/**
 * The equipped Battle Sprite under the gear grid: appetite, level and tier, harness,
 * chosen perk, and each ability with the client's upgrade and ultimate icons.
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
    const badges = el('div', null, 'badges');
    const appetite = el(
        'span',
        sprite.appetite
            ? 'Appetite ready'
            : `Appetite in ${Math.max(
                  1,
                  Math.ceil((Number(sprite.appetiteReturnsAt) - Date.now()) / 60000)
              )} min`,
        sprite.appetite ? 'badge good' : 'badge'
    );
    appetite.title = 'A Battle Sprite becomes hungry again twelve minutes after it last ate.';
    badges.append(
        el('span', `Level ${sprite.level}`, 'badge'),
        appetite,
        el('span', `Harness: ${sprite.harness}`, 'badge'),
        el('span', `Perk: ${sprite.perk || 'None'}`, 'badge')
    );
    identity.append(el('span', sprite.name, 'sprite-name'), badges);
    facts.append(identity);

    const abilities = el('div', null, 'sprite-abilities');
    for (const [index, skill] of (sprite.skills || []).entries())
        abilities.append(spriteAbility(sprite.config, skill, index));
    node.append(facts, abilities);
    return node;
}

/** One inventory cell in the console's item-tile language. */
function inventoryTile(item) {
    const tile = el('div', null, 'item-tile');
    tile.append(
        icon(item.config),
        el('span', item.name, 'item-name'),
        el(
            'small',
            `×${formatNumber(item.count)}${item.equippedSlotName ? ' · Equipped' : ''}`
        )
    );
    const rarity = rarityLine(item.rarity);
    if (rarity) tile.append(rarity);
    if (item.progression) tile.append(gearProgress(item));
    if (item.bound) tile.append(el('small', 'Bound'));
    if (item.variants?.length) tile.append(el('small', `UV: ${item.variants.join(', ')}`));
    if (item.accessories?.length)
        tile.append(el('small', `Accessories: ${item.accessories.join(', ')}`));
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
    eqGrid.append(spriteSlot(detail.sprites));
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

    const invGrid = el('div', null, 'item-grid portal-inventory');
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
