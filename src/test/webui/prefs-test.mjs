import test from 'node:test';
import assert from 'node:assert/strict';
import { read, schema, write } from '../../../frontend/assets/prefs.js';

test('unknown stored values fall back to the documented default', () => {
    for (const [key, values] of Object.entries(schema)) {
        assert.equal(read(key), values[0], 'Default for ' + key);
    }
});

test('numeric preferences return numbers, not strings', () => {
    assert.equal(typeof read('pageSize'), 'number');
    assert.equal(typeof read('pollScale'), 'number');
});

test('writing without browser storage still applies coercion', () => {
    assert.equal(write('pageSize', 999), 30);
    assert.equal(write('pollScale', '2'), 2);
    assert.equal(write('theme', 'chartreuse'), 'tortodrone');
    assert.equal(write('theme', 'dark'), 'tortodrone');
    assert.equal(write('theme', 'light'), 'catppuccin');
    assert.equal(write('clock', 'nonsense'), 'date');
    assert.equal(write('motion', 'reduce'), 'reduce');
});

test('the schema stays the single source of defaults', () => {
    assert.deepEqual(Object.keys(schema), [
        'theme',
        'pageSize',
        'pollScale',
        'clock',
        'motion'
    ]);
    assert.equal(schema.pageSize[0], 30);
});

test('a preference written by another tab is applied and announced here', async () => {
    // The static import above ran without browser globals; a query string gives this
    // test its own module instance so the storage listener can be installed for real.
    const handlers = new Map();
    const store = new Map([['tortodrone-theme', 'tortodrone']]);
    const windowDescriptor = Object.getOwnPropertyDescriptor(globalThis, 'window');
    const storageDescriptor = Object.getOwnPropertyDescriptor(globalThis, 'localStorage');
    Object.defineProperty(globalThis, 'window', {
        configurable: true,
        value: { addEventListener: (type, handler) => handlers.set(type, handler) }
    });
    Object.defineProperty(globalThis, 'localStorage', {
        configurable: true,
        value: {
            getItem: (key) => (store.has(key) ? store.get(key) : null),
            setItem: (key, value) => store.set(key, String(value)),
            removeItem: (key) => store.delete(key)
        }
    });
    try {
        const url = new URL('../../../frontend/assets/prefs.js', import.meta.url);
        url.searchParams.set('storage', 'test');
        const isolated = await import(url.href);
        const seen = [];
        isolated.subscribe((key, value) => seen.push([key, value]));
        assert.ok(handlers.has('storage'), 'the module listens for storage events');

        store.set('tortodrone-theme', 'catppuccin');
        handlers.get('storage')({ key: 'tortodrone-theme' });
        assert.equal(isolated.read('theme'), 'catppuccin');
        assert.deepEqual(seen, [['theme', 'catppuccin']]);

        handlers.get('storage')({ key: 'unrelated' });
        assert.deepEqual(seen, [['theme', 'catppuccin']], 'a key outside the schema is ignored');
    } finally {
        for (const [name, descriptor] of [
            ['window', windowDescriptor],
            ['localStorage', storageDescriptor]
        ]) {
            if (descriptor) Object.defineProperty(globalThis, name, descriptor);
            else delete globalThis[name];
        }
    }
});
