package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import org.tortodrone.protocol.SessionCodec;
import org.tortodrone.resources.ContentManager;

/** Regression for template place identity: an allocated id, never the former constant 10.
 *
 * <p>Bug report #22 saw the same instance number on every server because the first template
 * (the entry town) was handed a hard-coded {@code nextOid = 10}. The ids below the
 * private-interior range are the template space, so a fresh entry town is the first one
 * allocated; nothing may collide with the interior, interior-party or client-object ranges.
 */
public final class SceneInstanceIdTest {
    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        var registry = SceneRegistry.create(content);
        var entry = registry.entry();
        check(entry.map() == registry.catalog().entry(), "the entry instance serves the entry template");
        check(
                entry.map().town() && entry.index() == 0,
                "the entry template is a town whose first instance is the entry place");
        check(entry.oid() != 10, "a fresh entry instance is no longer the stale pinned id 10");
        check(entry.oid() == 1, "the first allocated template place takes the first id of its range");

        var ids = new ArrayList<Integer>();
        for (var map : registry.catalog().scenes())
            for (int index = 0; index < map.instances(); index++)
                ids.add(registry.instance(map.id(), index).oid());
        check(
                ids.size() == new HashSet<>(ids).size(),
                "every configured template instance owns a distinct place id: " + ids.size() + " places");
        check(ids.contains(1) && ids.stream().allMatch(id -> id >= 1 && id < 140), "template ids stay below 140");
        // 140..499 are private interiors, 500 + interior is their party fixture, and client
        // objects start at 1000; a template id in any of those ranges would alias a live object.
        check(
                ids.stream().noneMatch(id -> id >= 140),
                "template ids stay disjoint from private interiors and later object ranges");

        int interior = registry.destination(
                        registry.catalog().scenes().stream()
                                .filter(scene -> scene.kind().equals("level"))
                                .findFirst()
                                .orElseThrow()
                                .id(),
                        7)
                .oid();
        check(interior >= 140 && interior < 500, "private interiors keep their own range");
        int party = SessionCodec.interiorPartyOid(registry.destination(
                registry.catalog().scenes().stream()
                        .filter(scene -> scene.kind().equals("level"))
                        .findFirst()
                        .orElseThrow()
                        .id(),
                7));
        check(party >= 640 && party <= 999, "an interior party id stays below the client-object range");
        check(ids.stream().noneMatch(id -> id == party), "no template place aliases an interior party object");
        System.out.println(
                "PASS: entry town, template places, private interiors and party ids keep disjoint allocated id ranges");
    }
}
