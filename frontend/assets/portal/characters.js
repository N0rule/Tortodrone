import { icon, rarityLine, currency, spriteIcon } from '../components/artwork.js';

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

/**
 * Render the read-only character inspection view:
 * header + wallet, current equipment, saved loadouts, and searchable inventory.
 */
export function renderCharacterDetail(detail) {
    const root = el('div', null, 'stack');

    // Knight header with read-only rank and wallet
    const header = el('section', null, 'knight-header');
    const summary = el('div', null, 'character-identity');
    summary.append(el('h2', detail.name, 'character-name'));
    const badges = el('div', null, 'badges');
    badges.append(el('span', `Rank ${detail.rank}-${detail.subrank}`, 'badge gold'));
    if (Number(detail.prestige) > 0) {
        badges.append(el('span', `${formatNumber(detail.prestige)} prestige`, 'badge'));
    }
    badges.append(el('span', detail.online ? 'Online' : 'Offline', detail.online ? 'status online' : 'status'));
    badges.append(el('span', `Created ${formatDate(detail.createdAt)}`, 'badge'));
    summary.append(badges);

    const wallet = el('div', null, 'portal-wallet');
    const crownsItem = el('div', null, 'portal-wallet-item');
    crownsItem.append(currency('crowns', detail.crowns), el('small', 'Crowns'));
    const energyItem = el('div', null, 'portal-wallet-item');
    energyItem.append(currency('energy', detail.energy), el('small', 'Energy'));
    wallet.append(crownsItem, energyItem);

    header.append(summary, wallet);
    root.append(header);

    // Current equipment panel
    const eqPanel = el('section', null, 'panel');
    const eqHead = el('div', null, 'panel-heading');
    eqHead.append(el('h2', 'Current equipment'));
    const equippedCount = (detail.equipment || []).filter((s) => s.item).length;
    eqHead.append(el('span', `${equippedCount} equipped`, 'muted'));
    eqPanel.append(eqHead);

    const eqGrid = el('div', null, 'portal-equipment-grid');
    for (const slot of detail.equipment || []) {
        const card = el(
            'div',
            null,
            'portal-equipment-slot' + (slot.item ? '' : ' empty-slot')
        );
        if (slot.item) {
            card.append(icon(slot.item.config));
            const info = el('div', null, 'slot-info');
            info.append(
                el('span', slot.slotName, 'slot-label'),
                el('span', slot.item.name, 'slot-item-name')
            );
            const rarity = rarityLine(slot.item.rarity);
            if (rarity) info.append(rarity);
            const details = [`Level ${slot.item.level}`];
            if (slot.item.bound) details.push('Bound');
            info.append(el('small', details.join(' · '), 'muted'));
            if (slot.item.variants?.length) {
                const uvList = el('div', null, 'badges');
                for (const v of slot.item.variants) uvList.append(el('span', v, 'uv'));
                info.append(uvList);
            }
            if (slot.item.accessories?.length) {
                info.append(
                    el('small', `Accessories: ${slot.item.accessories.join(', ')}`, 'muted')
                );
            }
            card.append(info);
        } else {
            const info = el('div', null, 'slot-info');
            info.append(
                el('span', slot.slotName, 'slot-label'),
                el('span', slot.unlocked ? 'Empty slot' : 'Slot locked', 'muted')
            );
            card.append(info);
        }
        eqGrid.append(card);
    }
    eqPanel.append(eqGrid);
    root.append(eqPanel);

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

    // Read-only inventory panel with search & category filter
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

    const invGrid = el('div', null, 'inventory-grid');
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
        for (const item of filtered) {
            const card = el('div', null, 'inventory-card');
            card.append(icon(item.config));
            const body = el('div', null, 'inventory-card-body');
            body.append(el('span', item.name, 'inventory-card-name'));
            const rarity = rarityLine(item.rarity);
            if (rarity) body.append(rarity);
            const metaParts = [];
            if (item.category) metaParts.push(item.category);
            if (Number(item.count) > 1) metaParts.push(`×${formatNumber(item.count)}`);
            if (Number(item.level) > 1) metaParts.push(`Level ${item.level}`);
            if (metaParts.length) body.append(el('span', metaParts.join(' · '), 'inventory-card-meta'));

            const tags = el('div', null, 'inventory-card-tags');
            if (item.equippedSlotName) {
                tags.append(el('span', `Equipped (${item.equippedSlotName})`, 'badge good'));
            }
            if (item.bound) tags.append(el('span', 'Bound', 'badge'));
            if (item.variants?.length) {
                for (const v of item.variants) tags.append(el('span', v, 'uv'));
            }
            if (tags.childNodes.length) body.append(tags);
            if (item.accessories?.length) {
                body.append(
                    el('small', `Accessories: ${item.accessories.join(', ')}`, 'inventory-card-meta')
                );
            }
            card.append(body);
            invGrid.append(card);
        }
    }

    search.oninput = renderInventory;
    categorySelect.onchange = renderInventory;
    renderInventory();

    root.append(invPanel);
    return root;
}
