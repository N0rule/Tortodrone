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
 * allocated; nothing may collide with the framework objects, the interior, interior-party or
 * client-object ranges.
 *
 * <p>The framework objects own 1..6 (server, configuration, invocation, exchange, mission,
 * love test). A template place that took 1 aliased the server object, so the client answered
 * the entry town's place fetch from its one-object-per-oid cache with the {@code ServerObject}
 * and the crowd place director died with a ClassCastException before the town loaded.
 *
 * <p>The place id is not the instance number either: a town reports its shard as
 * {@code instanceId} (retail's Haven session records 1 for the town, 0 for interiors) while
 * the place object owns a framework-unique id.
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
        check(entry.oid() == 7, "the first allocated template place starts after the framework objects");
        check(entry.instanceId() == 1, "the entry town reports its instance number 1, not its place id");

        var ids = new ArrayList<Integer>();
        for (var map : registry.catalog().scenes())
            for (int index = 0; index < map.instances(); index++)
                ids.add(registry.instance(map.id(), index).oid());
        check(
                ids.size() == new HashSet<>(ids).size(),
                "every configured template instance owns a distinct place id: " + ids.size() + " places");
        check(ids.contains(7) && ids.stream().allMatch(id -> id > 6 && id < 140), "template ids stay below 140");
        // The server, configuration, invocation, exchange, mission and love-test objects own
        // 1..6 in every connection; a template place in that block aliases one of them.
        check(
                ids.stream().noneMatch(id -> id >= SessionCodec.SERVER_OID && id <= SessionCodec.LOVE_TEST_OID),
                "no template place aliases a framework object id");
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
        check(
                registry.destination(
                                        registry.catalog().scenes().stream()
                                                .filter(scene -> scene.kind().equals("level"))
                                                .findFirst()
                                                .orElseThrow()
                                                .id(),
                                        7)
                                .instanceId()
                        == 0,
                "an interior place reports instance number 0");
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
