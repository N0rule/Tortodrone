import { symbol } from '../../../../assets/components/symbols.js';
import { api } from '../api.js';
import { itemPicker } from '../components/item-picker.js';
import { el, button, routeLink, toolbar, panel, badge, gameMasterBadge, status, facts, details, input, select, tabs, text, number, copy, date, heat } from '../ui.js';
import { DataTable } from '../components/table.js';
import { edit, confirm, field, conflict, openDialog, localError } from '../components/dialog.js';
import {
    itemLine,
    currency,
    definitionsFor,
    itemTile,
    icon,
    variantEffects,
    gearProgress,
    inspectItemName,
    spriteIcon
} from '../components/items.js';
import { inspectItem, grantItem } from '../components/gear-editor.js';
import { spriteCard } from '../components/sprite-card.js';
import { spriteLoadout } from '../components/sprite-loadout.js';
import { emptyState } from '../components/states.js';

const slotNames = new Map([
    [0, 'Helmet'],
    [1, 'Armor'],
    [2, 'Shield'],
    [3, 'Costume helmet'],
    [4, 'Costume armor'],
    [6, 'Weapon 1'],
    [7, 'Weapon 2'],
    [8, 'Weapon 3'],
    [9, 'Weapon 4'],
    [10, 'Trinket 1'],
    [11, 'Trinket 2'],
    [15, 'Costume shield']
]);
const sectionNames = [
    ['equipment', 'Equipment'],
    ['inventory', 'Inventory'],
    ['sprites', 'Battle Sprites'],
    ['progression', 'Progression'],
    ['details', 'Details']
];
export async function mount(ctx) {
    const node = el('div', null, 'stack'),
        list = el('div'),
        profileHost = el('div', null, 'stack');
    let params = ctx.params,
        view,
        selectedKey = '',
        activeTab = sectionNames.some(([id]) => id === params.get('tab'))
            ? params.get('tab')
            : 'equipment',
        requestId = 0,
        bodyController,
        lastRevision,
        lastLive;
    const sections = new Map();
    const roster = new DataTable(
        [
            ['Knight', (k) => k.name],
            ['Account', (k) => k.username],
            [
                'Permission',
                (k) => (k.gameMaster ? gameMasterBadge() : badge('Player'))
            ],
            ['Status', (k) => status(k.online ? 'Online' : 'Offline', k.online)]
        ],
        {
            key: (k) => `${k.accountId}:${k.id}`,
            id: 'knights',
            address: true,
            caption: 'Knights',
            searchPlaceholder: 'Search knight, account or guild',
            exportName: 'knights',
            defaultSort: { index: 0 },
            selectable: true,
            // The dev and first-run state is "no knights yet", so it has to explain
            // itself and offer the page that does have an action.
            empty: {
                title: 'No knights exist yet',
                hint: 'Knights are created in the game client: connect to this server, make a character, and it appears here on the next refresh.',
                action: { label: 'Open accounts', run: () => ctx.go('accounts') },
                icon: 'knights'
            },
            bulkActions: (selected) => [
                button(
                    'Copy names',
                    () => copy(selected().map((k) => k.name).join('\n'), 'Knight names copied.'),
                    'secondary',
                    () => selected().length > 0
                ),
                button(
                    'Copy accounts',
                    () =>
                        copy(
                            [...new Set(selected().map((k) => k.username))].join('\n'),
                            'Account names copied.'
                        ),
                    'secondary',
                    () => selected().length > 0
                ),
                button(
                    'Open profile',
                    () => {
                        const [first] = selected();
                        if (first)
                            ctx.go('knights', {
                                username: first.username,
                                knight: first.name
                            });
                    },
                    'secondary',
                    () => selected().length === 1
                )
            ],
            actions: (get) => [
                routeLink(
                    'Open profile',
                    'knights',
                    { username: get().username, knight: get().name },
                    'button'
                )
            ],
            filters: [
                [
                    'Status',
                    ['All', 'Online', 'Offline'],
                    (k, v) => v === 'All' || k.online === (v === 'Online')
                ]
            ]
        }
    );
    list.append(roster.node);
    node.append(list, profileHost);
    const fixed = () => ({
        username: view.username,
        knight: view.name,
        accountId: view.profile.accountId,
        worldId: view.profile.worldId,
        revision: view.profile.revision
    });
    const definition = (item) => view.definitions.find((d) => d.config === item.config);
    const inspect = (item) => inspectItem(definition(item), item, fixed(), ctx.admin);
    const header = el('div', null, 'knight-header'),
        name = el('h2', null, 'knight-name'),
        badges = el('div', null, 'badges'),
        accountLink = el('a'),
        left = el('div', null, 'knight-identity'),
        wallet = el('div', null, 'knight-wallet');
    const account = el('div', null, 'knight-account');
    account.append(el('span', 'Account'), accountLink);
    left.append(name, badges, account);
    header.append(left, wallet);
    // `aria-disabled` plus a reason, not native `disabled`: a natively disabled button
    // cannot take focus, so a moderator's Crowns and Energy were three dead controls with
    // the explanation unreachable by keyboard — against the rule the rest of the
    // application keeps.
    const moneyReason = () =>
        ctx.admin || 'Changing a Knight’s currency or progression needs an administrator role.';
    const crowns = button('', () => editCurrency('CROWNS'), 'secondary', moneyReason, {
            showReason: true
        }),
        energy = button('', () => editCurrency('ENERGY'), 'secondary', moneyReason, {
            showReason: true
        }),
        prestige = button('', editProgress, 'secondary', moneyReason, { showReason: true });
    wallet.append(crowns, energy, prestige);
    const actions = toolbar(button('All Knights', () => ctx.go('knights')));
    if (ctx.admin)
        actions.append(
            button('Grant item', () => grantItem(fixed())),
            button('Edit progression', editProgress),
            button(
                'Delete Knight',
                () =>
                    confirm(
                        'Delete ' + view.name,
                        'knight-delete',
                        fixed(),
                        [field('nameConfirmation', 'Type ' + view.name)],
                        'Deletes this Knight and its owned state. This cannot be undone.'
                    ),
                'danger'
            )
        );
    const content = el('div', null, 'stack');
    let tabBar;
    function editCurrency(kind) {
        edit(
            kind === 'CROWNS' ? 'Manage Crowns' : 'Manage Energy',
            'knight-currency',
            [
                field('operation', 'Operation', 'set', 'text', [
                    ['set', 'Set total'],
                    ['delta', 'Add / subtract']
                ]),
                field(
                    'amount',
                    'Amount',
                    kind === 'CROWNS' ? view.profile.crowns : view.profile.energy,
                    'number',
                    null,
                    { step: 1 }
                )
            ],
            { ...fixed(), currency: kind }
        );
    }
    function editProgress() {
        const p = view.profile.progress;
        edit(
            'Progression · ' + view.name,
            'knight-progress',
            [
                field('rank', 'Rank', p.rank, 'number', null, { min: 1, max: 10, step: 1 }),
                field('subrank', 'Subrank', p.subrank, 'number', null, { min: 1, max: 4, step: 1 }),
                field('prestige', 'Prestige', p.prestige, 'number', null, {
                    min: 0,
                    max: 2147483647,
                    step: 1
                }),
                ...(!view.sprites.length
                    ? [
                          field('sprite', 'First Battle Sprite (optional)', '', 'text', [
                              ['', 'Leave unchanged'],
                              ['Drakon', 'Drakon'],
                              ['Seraphynx', 'Seraphynx'],
                              ['Maskeraith', 'Maskeraith']
                          ])
                      ]
                    : [])
            ],
            fixed()
        );
    }
    function updateHeader() {
        text(name, view.name);
        badges.replaceChildren(
            badge(`Rank ${view.profile.progress.rank}-${view.profile.progress.subrank}`),
            status(view.online ? 'Online' : 'Offline', view.online),
            view.gameMaster ? gameMasterBadge() : badge('Player'),
            badge(view.guild || 'No guild')
        );
        text(accountLink, view.username);
        accountLink.href = '#accounts?' + new URLSearchParams({ username: view.username });
        for (const [button, kind, value] of [
            [crowns, 'crowns', view.profile.crowns],
            [energy, 'energy', view.profile.energy],
            [prestige, 'prestige', view.profile.progress.prestige]
        ]) {
            if (button.dataset.value !== String(value)) {
                button.replaceChildren(
                    currency(kind, value),
                    el('small', kind[0].toUpperCase() + kind.slice(1))
                );
                button.dataset.value = value;
            }
        }
    }
    function equipmentPicker(index) {
        const current = view.profile.items.find((i) => i.equippedSlot === index),
            snapshot = fixed();
        const root = el('div', null, 'stack'),
            grid = el('div', null, 'item-grid'),
            search = input('Search compatible equipment');
        const filter = select('Equipment filter', [
            ['all', 'All compatible'],
            ['equipped', 'Currently equipped'],
            ['unequipped', 'Not equipped'],
            ['uv', 'With Unique Variants']
        ]);
        let selected = null,
            grant = '',
            picker;
        const canEdit = ctx.admin && view.unlockedSlots.includes(index);
        root.append(
            el(
                'p',
                !view.unlockedSlots.includes(index)
                    ? 'Activate a slot upgrade in the game to use this slot.'
                    : 'Equip owned gear or grant a compatible item. Equipping applies the item’s binding rules.'
            )
        );
        if (current)
            root.append(
                toolbar(
                    button('Inspect / edit equipped item', () => inspect(current)),
                    button('Unequip', () => {
                        selected = current.id;
                        grant = '';
                        root.dataset.unequip = 'true';
                        for (const tile of grid.children)
                            tile.setAttribute('aria-pressed', 'false');
                        selection.className = 'selected-item';
                        selection.textContent = 'Selected · Unequip ' + definition(current)?.name;
                    })
                )
            );
        for (const b of root.querySelectorAll('button'))
            if (b.textContent.trim() === 'Unequip') b.disabled = !canEdit;
        const selection = el('p', 'Choose an item.', 'muted');
        const candidates = view.profile.items.filter((i) =>
            definition(i)?.compatibleSlots.includes(index)
        );
        for (const item of candidates) {
            const def = definition(item),
                tile = itemTile(def, item, () => {
                    selected = item.id;
                    grant = '';
                    root.dataset.unequip = 'false';
                    for (const child of grid.children)
                        child.setAttribute('aria-pressed', child === tile);
                    selection.className = 'selected-item';
                    selection.textContent = 'Selected · Equip ' + def.name;
                });
            tile.dataset.search = def.name.toLowerCase();
            tile.dataset.equipped = item.equippedSlot != null;
            tile.dataset.uv = !!item.variants.length;
            if (item.variants.length) tile.append(variantEffects(def, item.variants));
            grid.append(tile);
        }
        const applyFilter = () => {
            for (const tile of grid.children)
                if (tile.dataset.search)
                    tile.hidden =
                        !tile.dataset.search.includes(search.value.toLowerCase()) ||
                        (filter.value === 'equipped' && tile.dataset.equipped !== 'true') ||
                        (filter.value === 'unequipped' && tile.dataset.equipped === 'true') ||
                        (filter.value === 'uv' && tile.dataset.uv !== 'true');
        };
        search.oninput = filter.onchange = applyFilter;
        root.append(toolbar(search, filter), grid, selection);
        if (!candidates.length)
            grid.append(
                emptyState({
                    compact: true,
                    icon: 'search',
                    title: 'No owned item fits this slot',
                    message:
                        'Compatible gear is either equipped already or not owned yet. The grant picker below adds any item this slot accepts.'
                })
            );
        if (canEdit) {
            const grantSection = el('details');
            grantSection.append(el('summary', 'Grant and equip'));
            picker = itemPicker(
                (def) => {
                    if (!def.compatibleSlots.includes(index))
                        throw localError('This item is not compatible with this slot.');
                    selected = 0;
                    grant = def.config;
                    root.dataset.unequip = 'false';
                    selection.className = 'selected-item';
                    selection.textContent = 'Selected · Grant and equip ' + def.name;
                },
                { grantable: true, compatibleSlot: index, exportable: false }
            );
            grantSection.append(picker.node);
            root.append(grantSection);
        }
        openDialog({
            title: slotNames.get(index) || 'Equipment',
            content: root,
            target: snapshot.worldId,
            revision: snapshot.revision,
            submit: canEdit ? 'Save equipment' : 'Close',
            notifySaved: canEdit,
            dispose: () => picker?.dispose(),
            isDirty: () => canEdit && selected !== null,
            onSubmit: async () => {
                if (!canEdit) return;
                if (selected === null) throw localError('Choose an item or Unequip.');
                await api.change('equipment', {
                    ...snapshot,
                    itemId: selected,
                    slot: root.dataset.unequip === 'true' ? '' : index,
                    grant
                });
            }
        });
    }
    function equipment() {
        const grid = el('div', null, 'equipment-grid'),
            cache = new Map(),
            spriteSlot = el('div', null, 'equipment-slot sprite-slot'),
            // The equipped Sprite card answers "what exactly is deployed", which the
            // grid cell cannot: appetite, harness, perk and every bought upgrade.
            spriteHost = el('div', null, 'sprite-loadout-host');
        // The equipped Battle Sprite is part of the Knight's loadout, so it answers the
        // same "what is this Knight wearing" question as the twelve gear slots.
        function updateSpriteSlot() {
            const equipped = view.sprites.find((s) => s.selected);
            const signature = equipped
                ? JSON.stringify([
                      equipped.state.id,
                      equipped.state.level,
                      equipped.state.heat,
                      equipped.iconTier
                  ])
                : 'none';
            if (spriteSlot.dataset.signature === signature) return;
            spriteSlot.dataset.signature = signature;
            spriteSlot.classList.toggle('empty-slot', !equipped);
            const info = el('div', null, 'slot-info');
            info.append(el('span', 'Battle Sprite', 'slot-label'));
            if (equipped) {
                info.append(
                    el(
                        'span',
                        equipped.state.name || equipped.state.config.split('/').at(-1)
                    )
                );
                const progress = el('div', null, 'gear-progress');
                progress.append(
                    el(
                        'small',
                        `Level ${equipped.displayedLevel} · ${(equipped.state.heat * 100).toFixed(1)}% Heat`
                    )
                );
                const bar = heat(equipped.state.heat);
                bar.setAttribute('aria-label', 'Sprite heat to next level');
                progress.append(bar);
                info.append(progress, el('small', 'Equipped'));
                spriteSlot.replaceChildren(
                    spriteIcon(equipped.state.config, equipped.iconTier),
                    info
                );
            } else {
                const emptyIcon = symbol('sprites');
                if (emptyIcon) emptyIcon.classList.add('slot-icon');
                info.append(el('span', 'No battle sprite equipped'));
                spriteSlot.replaceChildren(emptyIcon || el('span'), info);
            }
        }
        function updateSpriteCard() {
            const equipped = view.sprites.find((s) => s.selected);
            const signature = equipped
                ? JSON.stringify([
                      equipped.state.id,
                      equipped.state.level,
                      equipped.state.powers,
                      equipped.state.perk,
                      equipped.state.heat,
                      equipped.harness?.id,
                      equipped.hungry,
                      equipped.appetiteReturnsAt,
                      equipped.displayedLevel
                  ])
                : 'none';
            if (spriteHost.dataset.signature === signature) return;
            spriteHost.dataset.signature = signature;
            spriteHost.replaceChildren(spriteLoadout(equipped || null));
        }
        function update() {
            const slots = new Map(
                [6, 7, 8, 9, 0, 1, 2, 3, 4, 15, 10, 11].map((i) => [i, slotNames.get(i)])
            );
            for (const item of view.profile.items)
                if (item.equippedSlot != null && !slots.has(item.equippedSlot))
                    slots.set(item.equippedSlot, `Equipment ${item.equippedSlot}`);
            const desired = [...slots].map(([index, title]) => {
                const item = view.profile.items.find((i) => i.equippedSlot === index),
                    def = item && definition(item);
                let slot = cache.get(index);
                if (!slot) {
                    slot = button(
                        '',
                        () => {
                            const current = view.profile.items.find(
                                (i) => i.equippedSlot === index
                            );
                            return equipmentPicker(index);
                        },
                        'equipment-slot'
                    );
                    cache.set(index, slot);
                }
                const signature = JSON.stringify([item || null, view.unlockedSlots]);
                if (slot.dataset.signature === signature) return slot;
                slot.dataset.signature = signature;
                slot.classList.toggle('empty-slot', !item);
                slot.classList.toggle('locked-slot', !view.unlockedSlots.includes(index));
                const info = el('div', null, 'slot-info');
                info.append(
                    el(
                        'span',
                        title + (!view.unlockedSlots.includes(index) ? ' · Locked' : ''),
                        'slot-label'
                    )
                );
                info.append(
                    el(
                        'span',
                        item
                            ? def?.name || item.config.split('/').at(-1)
                            : view.unlockedSlots.includes(index)
                              ? 'Available slot'
                              : 'Slot upgrade required'
                    )
                );
                if (item && def?.progression) info.append(gearProgress(def, item));
                if (item?.variants.length) info.append(variantEffects(def, item.variants));
                if (item?.bound) info.append(el('small', 'Bound'));
                const emptyIcon = symbol(
                    'slot-' +
                        (index >= 6 && index <= 9
                            ? 'weapon'
                            : index === 0
                              ? 'helmet'
                              : index === 1
                                ? 'armor'
                                : index === 2
                                  ? 'shield'
                                  : index === 10 || index === 11
                                    ? 'trinket'
                                    : 'costume')
                );
                // An empty slot only shows client art; with none available it is a
                // labelled outline rather than a drawn placeholder.
                if (emptyIcon) emptyIcon.classList.add('slot-icon');
                slot.replaceChildren(
                    item ? icon(item.config, def?.rarity) : emptyIcon || el('span'),
                    info
                );
                slot.dataset.slot = index;
                // A locked slot stays reachable so it can say why it is locked; a native
                // `disabled` removed both the control and the sentence.
                if (!item && !view.unlockedSlots.includes(index)) {
                    slot.setAttribute('aria-disabled', 'true');
                    slot.dataset.usable = 'false';
                    slot.title = `Slot ${index} is not unlocked for this Knight.`;
                    slot.dataset.reason = slot.title;
                } else {
                    // The reason goes with the refusal: a slot that unlocked kept its
                    // "not unlocked for this Knight" tooltip while the click worked.
                    slot.removeAttribute('aria-disabled');
                    slot.removeAttribute('title');
                    delete slot.dataset.usable;
                    delete slot.dataset.reason;
                }
                return slot;
            });
            updateSpriteSlot();
            updateSpriteCard();
            desired.push(spriteSlot);
            const wanted = new Set(desired);
            for (const child of [...grid.children]) if (!wanted.has(child)) child.remove();
            desired.forEach((child, i) => {
                if (grid.children[i] !== child) grid.insertBefore(child, grid.children[i] || null);
            });
        }
        update();
        const node = el('div', null, 'stack');
        node.append(panel('Equipped gear', grid), spriteHost);
        return { node, update };
    }
    function inventory() {
        const node = el('div', null, 'stack'),
            search = input('Search inventory'),
            category = select('Inventory category', [['', 'All categories']], ''),
            mode = select(
                'Inventory view',
                [
                    ['grid', 'Icon grid'],
                    ['list', 'Compact list']
                ],
                'grid'
            );
        const sort = select(
            'Sort inventory',
            [
                ['name', 'Name'],
                ['level', 'Level'],
                ['count', 'Quantity'],
                ['equipped', 'Equipped first']
            ],
            'name'
        );
        search.placeholder = 'Search inventory';
        const grid = el('div', null, 'item-grid'),
            result = el('div'),
            count = el('span', null, 'muted');
        const table = new DataTable(
            [
                ['Item', (i) => itemLine(definition(i), i), (i) => definition(i)?.name || i.config],
                ['Quantity', (i) => i.count],
                [
                    'Equipment',
                    (i) =>
                        i.equippedSlot == null
                            ? 'Unequipped'
                            : slotNames.get(i.equippedSlot) || i.equippedSlot
                ],
                [
                    'Level / Heat',
                    (i) =>
                        definition(i)?.progression
                            ? `${i.level + 1} / ${(i.heatProgress * 100).toFixed(1)}%`
                            : '—'
                ],
                ['Binding', (i) => (i.bound ? 'Bound' : 'Unbound')]
            ],
            {
                search: false,
                id: 'knight-inventory',
                caption: 'Owned inventory',
                searchPlaceholder: 'Search item',
                exportName: 'knight-inventory',
                // An inventory row is an item, not a knight: the link built its route
                // from `username`/`name`, which an item record does not carry, so every
                // row pointed at `#knights?username=undefined&knight=undefined` and
                // landed on "No such knight". The inspector is the same one the
                // equipment grid opens.
                actions: (get) => [button('Inspect', () => inspect(get()), 'secondary')]
            }
        );
        let page = 1,
            noItems = null;
        const previous = button('Previous', () => {
                page--;
                update();
            }),
            next = button('Next', () => {
                page++;
                update();
            }),
            cache = new Map();
        result.append(grid, table.node);
        node.append(toolbar(search, category, sort, mode), result, toolbar(count, previous, next));
        function update() {
            const old = category.value;
            const categories = [...new Set(view.definitions.map((d) => d.category))].sort();
            if (category.dataset.signature !== categories.join('|')) {
                category.replaceChildren(
                    ...[['', 'All categories'], ...categories.map((c) => [c, c])].map(
                        ([id, title]) => {
                            const o = el('option', title);
                            o.value = id;
                            return o;
                        }
                    )
                );
                category.value = old;
                category.dataset.signature = categories.join('|');
            }
            const q = search.value.toLowerCase();
            const rows = view.profile.items.filter(
                (i) =>
                    (!q || `${definition(i)?.name} ${i.config}`.toLowerCase().includes(q)) &&
                    (!category.value || definition(i)?.category === category.value)
            );
            rows.sort((a, b) =>
                sort.value === 'level'
                    ? b.level - a.level
                    : sort.value === 'count'
                      ? b.count - a.count
                      : sort.value === 'equipped'
                        ? (b.equippedSlot != null) - (a.equippedSlot != null)
                        : (definition(a)?.name || a.config).localeCompare(
                              definition(b)?.name || b.config
                          )
            );
            const pages = Math.max(1, Math.ceil(rows.length / 48));
            page = Math.min(page, pages);
            text(count, `${rows.length} items · ${page} / ${pages}`);
            previous.disabled = page <= 1;
            next.disabled = page >= pages;
            grid.hidden = mode.value !== 'grid';
            table.node.hidden = mode.value !== 'list';
            previous.hidden = next.hidden = mode.value !== 'grid';
            if (mode.value === 'list') {
                table.update(rows);
                return;
            }
            const desired = rows.slice((page - 1) * 48, page * 48).map((item) => {
                let entry = cache.get(item.id);
                const signature = JSON.stringify(item);
                if (!entry || entry.signature !== signature) {
                    const tile = itemTile(definition(item), item, () =>
                        inspect(view.profile.items.find((i) => i.id === item.id))
                    );
                    if (entry) {
                        entry.tile.replaceChildren(...tile.childNodes);
                        entry.signature = signature;
                    } else {
                        entry = { tile, signature };
                        cache.set(item.id, entry);
                    }
                }
                return entry.tile;
            });
            if (!desired.length) {
                // One empty-state idiom for the whole application, and an action: the
                // bare line used to tell an operator that nothing matched without
                // offering the reset that would make something match.
                noItems ??= emptyState({
                    compact: true,
                    icon: 'search',
                    title: 'No items match these filters',
                    message:
                        "The whole catalogue is searched here, narrowed by a term and a category.",
                    action: {
                        label: 'Clear filters',
                        run: () => {
                            search.value = '';
                            category.value = '';
                            sort.value = 'name';
                            mode.value = 'grid';
                            page = 1;
                            update();
                        }
                    }
                });
                desired.push(noItems);
            }
            const wanted = new Set(desired);
            for (const child of [...grid.children]) if (!wanted.has(child)) child.remove();
            desired.forEach((child, i) => {
                if (grid.children[i] !== child) grid.insertBefore(child, grid.children[i] || null);
            });
            const ids = new Set(view.profile.items.map((i) => i.id));
            for (const key of cache.keys()) if (!ids.has(key)) cache.delete(key);
        }
        search.oninput =
            category.onchange =
            sort.onchange =
            mode.onchange =
                () => {
                    page = 1;
                    update();
                };
        update();
        return { node, update };
    }
    function sprites() {
        const node = el('div', null, 'sprite-grid'),
            cards = new Map(),
            empty = emptyState({
                compact: true,
                icon: 'sprites',
                title: 'This Knight owns no Battle Sprites',
                message:
                    'Sprites are earned in game, so there is nothing to grant from here. A Knight that has finished the Battle Sprite story shows its roster on this tab.'
            });
        function update() {
            const desired = view.sprites.map((s) => {
                let card = cards.get(s.state.id);
                if (!card) {
                    card = spriteCard();
                    cards.set(s.state.id, card);
                }
                card.update(s);
                return card.node;
            });
            if (!desired.length) desired.push(empty);
            const wanted = new Set(desired);
            for (const child of [...node.children]) if (!wanted.has(child)) child.remove();
            desired.forEach((child, i) => {
                if (node.children[i] !== child) node.insertBefore(child, node.children[i] || null);
            });
            const ids = new Set(view.sprites.map((s) => s.state.id));
            for (const id of cards.keys()) if (!ids.has(id)) cards.delete(id);
        }
        update();
        return { node, update };
    }

    /** Learned recipes as named rows, each one a route into the item it makes. */
    /**
     * Saved equipment snapshots, one row each. The old panel printed
     * `details('Saved loadouts (read only)', …)` — a JSON.stringify of the raw records,
     * so an operator with ten loadouts had to read braces to find a name.
     */
    function loadoutList(loadouts) {
        const node = el('div', null, 'stack-tight');
        node.append(el('h3', `Saved loadouts (${loadouts.length})`));
        if (!loadouts.length) {
            node.append(
                el(
                    'p',
                    'This knight has no saved loadout. Loadouts are saved in the game client, one snapshot of the equipped gear at a time.',
                    'muted'
                )
            );
            return node;
        }
        const list = el('ul', null, 'recipe-list');
        for (const loadout of loadouts) {
            const row = el('li', null, 'recipe-row');
            const equipment = loadout.equipment || [];
            row.append(
                el('strong', loadout.name || 'Untitled loadout'),
                el(
                    'small',
                    [
                        `${equipment.length} ${equipment.length === 1 ? 'piece' : 'pieces'}`,
                        loadout.pvp ? 'PvP set' : null,
                        loadout.sprite ? `battle sprite ${loadout.sprite}` : null,
                        loadout.harness ? `harness ${loadout.harness}` : null,
                        loadout.perk == null ? null : `perk ${loadout.perk}`
                    ]
                        .filter(Boolean)
                        .join(' · '),
                    'muted'
                )
            );
            if (equipment.length) {
                const gear = el('span', null, 'muted');
                gear.textContent = equipment.join(', ');
                row.append(gear);
            }
            list.append(row);
        }
        node.append(list);
        return node;
    }

    function recipeList(recipes) {
        const node = el('div', null, 'stack-tight');
        node.append(el('h3', `Learned recipes (${recipes.length})`));
        if (!recipes.length) {
            node.append(
                el(
                    'p',
                    'This knight has not learned a recipe yet. Recipes are learned at the forge in the game client.',
                    'muted'
                )
            );
            return node;
        }
        const list = el('ul', null, 'recipe-list'),
            rows = new Map();
        for (const recipe of recipes) {
            const row = el('li', null, 'recipe-row');
            // A recipe is an item, so it wears that item's client art: the row used to
            // be the raw config path, the one thing on the page that was neither art
            // nor a name an operator could read.
            const line = itemLine(undefined, { config: recipe.config });
            rows.set(recipe.config, { row, line });
            row.append(
                line,
                el(
                    'small',
                    `${recipe.crafted ? 'crafted' : 'not crafted'} · expires ${recipe.expires ? date(recipe.expires) : 'never'}`,
                    'muted'
                )
            );
            list.append(row);
        }
        // The view's definitions cover the gear a knight wears, not what they have
        // learned to craft, so the names for these rows are read once and swapped in;
        // the config path stands in until then rather than a blank frame.
        definitionsFor([...rows.keys()])
            .then((definitions) => {
                for (const [config, { row, line }] of rows) {
                    const definition = definitions.get(config);
                    if (!definition || !row.isConnected) continue;
                    line.replaceWith(itemLine(definition, { config }));
                }
            })
            .catch(() => {});
        node.append(list);
        return node;
    }

    function simpleSection() {
        const node = el('div');
        function update() {
            const p = view.profile;
            node.replaceChildren(
                activeTab === 'progression'
                    ? panel(
                          'Progression',
                          facts([
                              ['Rank', `${p.progress.rank}-${p.progress.subrank}`],
                              ['Prestige', number(p.progress.prestige)],
                              ['Saved loadouts', p.town.loadouts.length],
                              ['Learned recipes', p.town.recipes.length]
                          ]),
                          // A count nobody can open is trivia: each learned recipe
                          // names an item, so each one leads to that item.
                          recipeList(p.town.recipes),
                          loadoutList(p.town.loadouts)
                      )
                    : panel(
                          'Knight details',
                          facts([
                              [
                                  'Account',
                                  routeLink(
                                      view.username,
                                      'accounts',
                                      { username: view.username },
                                      'quiet link'
                                  )
                              ],
                              ['Guild', view.guild || 'No guild'],
                              ['Status', view.online ? 'Online' : 'Offline'],
                              ['Permission', view.gameMaster ? 'Game Master' : 'Player'],
                              [
                                  'Rank',
                                  `${p.progress.rank}-${p.progress.subrank} · prestige ${number(p.progress.prestige)}`
                              ],
                              ['Saved loadouts', p.town.loadouts.length],
                              ['Learned recipes', p.town.recipes.length],
                              ['Inventory stacks', p.items.length],
                              ['Sprites', view.sprites.length]
                          ]),
                          toolbar(
                              routeLink(
                                  'Audit events naming this knight',
                                  'audit',
                                  { target: view.username },
                                  'button secondary'
                              ),
                              button(
                                  'Edit progression',
                                  editProgress,
                                  'secondary',
                                  () => !!ctx.admin,
                                  {
                                      unavailable:
                                          'Changing a knight’s level, skills or sprites needs an administrator role. A moderator can read this page but not rewrite it.'
                                  }
                              ),
                              button(
                                  'Grant item',
                                  () => grantItem(fixed()),
                                  'secondary',
                                  () => !!ctx.admin,
                                  {
                                      unavailable:
                                          'Granting an item needs an administrator role; a moderator can inspect this knight but cannot put anything in its inventory.'
                                  }
                              )
                          ),
                          details('Identifiers and revision', {
                              worldId: p.worldId,
                              accountId: p.accountId,
                              rosterId: p.knightId,
                              revision: p.revision
                          })
                      )
            );
        }
        update();
        return { node, update };
    }
    function showTab() {
        bodyController = sections.get(activeTab);
        if (!bodyController) {
            bodyController =
                activeTab === 'equipment'
                    ? equipment()
                    : activeTab === 'inventory'
                      ? inventory()
                      : activeTab === 'sprites'
                        ? sprites()
                        : simpleSection();
            sections.set(activeTab, bodyController);
        } else bodyController.update();
        content.replaceChildren(bodyController.node);
    }
    async function refresh() {
        const id = ++requestId;
        const username = params.get('username'),
            knight = params.get('knight'),
            key = `${username}:${knight}`;
        if (!username || !knight) {
            list.hidden = false;
            profileHost.hidden = true;
            const rows = await ctx.request('knights-all');
            if (id === requestId) roster.update(rows);
            return;
        }
        if (selectedKey === key && view) {
            const probe = await ctx.request('knight-state', { username, knight });
            if (id !== requestId) return;
            if (
                probe.state.worldId === view.profile.worldId &&
                probe.state.revision === view.profile.revision
            ) {
                view.online = probe.online;
                view.gameMaster = probe.state.gameMaster;
                for (const sprite of view.sprites) {
                    sprite.online = probe.online;
                    sprite.active = probe.available ? sprite.state.id === probe.deployed : null;
                    sprite.live = sprite.state.id === probe.deployed ? probe.live : null;
                }
                updateHeader();
                if (activeTab === 'sprites' || activeTab === 'equipment') bodyController?.update();
                return;
            }
        }
        let result;
        try {
            result = await ctx.request('knight-view', { username, knight });
        } catch (error) {
            if (id !== requestId) return;
            // The server answers a missing knight with 422 and a stale one with
            // 409; both mean "this link is out of date", which is exactly the
            // panel below. Only a real failure replaces the page.
            if (![404, 409, 422].includes(error?.status)) throw error;
            // A stale or mistyped link names a knight that is gone; the roster is
            // still the useful page, so the miss renders beside it instead of
            // replacing it.
            view = null;
            selectedKey = '';
            list.hidden = false;
            profileHost.hidden = false;
            profileHost.replaceChildren(
                panel(
                    'No such knight',
                    el(
                        'p',
                        `There is no knight named “${knight}” on account “${username}”. It may have been deleted, renamed, or the link may be stale.`,
                        'muted'
                    ),
                    el('p', error.message, 'muted small'),
                    toolbar(
                        routeLink('Back to all knights', 'knights', {}, 'button secondary'),
                        routeLink(
                            'Open this account',
                            'accounts',
                            { username },
                            'button secondary'
                        )
                    )
                )
            );
            const rows = await ctx.request('knights-all').catch(() => []);
            if (id === requestId) roster.update(rows);
            return;
        }
        if (id !== requestId) return;
        const switched = selectedKey !== key;
        view = result;
        selectedKey = key;
        list.hidden = true;
        profileHost.hidden = false;
        updateHeader();
        conflict(view.profile.worldId, view.profile.revision);
        if (switched) {
            sections.clear();
            tabBar = tabs(sectionNames, activeTab, (tab) =>
                ctx.go('knights', { username: view.username, knight: view.name, tab })
            );
            // The strip has to name the region it switches, or a tab is a button
            // wearing a role it does not complete.
            tabBar.bindPanel(content);
            profileHost.replaceChildren(header, actions, tabBar, content);
            showTab();
        } else if (
            lastRevision !== view.profile.revision ||
            (activeTab === 'sprites' && lastLive !== JSON.stringify(view.sprites))
        )
            bodyController?.update();
        lastRevision = view.profile.revision;
        lastLive = JSON.stringify(view.sprites);
    }
    await refresh();
    return {
        node,
        interval: 6000,
        refresh,
        async navigate(next) {
            requestId++;
            // The list keeps its search in the address; an in-app link has to move the
            // box, not only a reloaded document.
            roster.setQuery(next.get('search') ?? '');
            const nextTab = sectionNames.some(([id]) => id === next.get('tab'))
                ? next.get('tab')
                : 'equipment';
            params = next;
            if (next.get('username') + ':' + next.get('knight') === selectedKey && view) {
                const returning = profileHost.hidden;
                list.hidden = true;
                profileHost.hidden = false;
                if (activeTab !== nextTab) {
                    activeTab = nextTab;
                    showTab();
                    tabBar.setSelected(activeTab);
                }
                if (returning) await refresh();
            } else {
                activeTab = nextTab;
                await refresh();
            }
        }
    };
}
