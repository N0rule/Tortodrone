import test from 'node:test';
import assert from 'node:assert/strict';
import { newsDocument } from '../../../frontend/admin/app/assets/pages/news.js';

test('visual News saves omit the empty action key rejected by the native schema', () => {
    const banner = { image: 'featured.png', tooltip: '', url: '', action: '', argument: '' };
    const draft = { enabled: true, packs: [{ featured: banner }] };
    const before = structuredClone(draft);
    assert.deepEqual(newsDocument(draft), {
        enabled: true,
        packs: [{ featured: { image: 'featured.png' } }]
    });
    assert.deepEqual(draft, before, 'saving must not rewrite the open draft');
});

test('explicit Depot actions, tooltips and URLs survive visual serialization', () => {
    const featured = {
        image: 'featured.png',
        tooltip: 'Open the Depot',
        url: 'https://example.test/',
        action: 'depot',
        argument: ''
    };
    const result = newsDocument({ enabled: false, packs: [{ featured }] });
    assert.deepEqual(result.packs[0].featured, {
        image: 'featured.png',
        tooltip: 'Open the Depot',
        url: 'https://example.test/',
        action: 'depot'
    });
    assert.equal(result.enabled, false);
});

test('a pack serializes one banner and no lower spotlights', () => {
    const result = newsDocument({
        enabled: true,
        packs: [
            { featured: { image: 'featured.png', tooltip: '', url: '', action: '', argument: '' } },
            { featured: { image: 'patch.png', tooltip: 'Patch notes', url: '', action: '', argument: '' } }
        ]
    });
    assert.deepEqual(
        result.packs.map((p) => Object.keys(p)),
        [['featured'], ['featured']]
    );
    assert.equal(result.packs[1].featured.tooltip, 'Patch notes');
});
