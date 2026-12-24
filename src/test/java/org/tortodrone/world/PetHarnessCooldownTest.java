package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import java.util.*;
import org.tortodrone.core.character.KnightProgress;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.core.town.*;
import org.tortodrone.core.world.*;
import org.tortodrone.resources.SceneCatalog;
import org.tortodrone.support.ContentFixture;

/** The equipped harness must shorten the served skill deadline, and a refreshed skill must stay
 *  usable even when the previous pose has not cleared yet. Masks the owner's report: with the
 *  Dev/Ultimate Harness the ring refreshes fast but the skill could not be used again. */
public final class PetHarnessCooldownTest {
    private static final int KNIGHT = 10, SCENE = 398;

    public static void main(String[] args) throws Exception {
        var catalog = SceneCatalog.load(ContentFixture.path("maps"));
        var scenes = new SceneRegistry(catalog);
        var town = TownCatalog.load(ContentFixture.path("town/catalog.json"));
        scenes.town(town);
        scenes.petFires(FireCatalog.load(ContentFixture.path("town/pet-fires.json")));
        check(
                town.harnessRecharge("Dev/Ultimate Harness") == .2f,
                "the Dev/Ultimate Harness resolves to 0.2x recharge");
        check(
                "NORMAL".equals(town.harnessDamage("Dev/Ultimate Harness")),
                "the Dev/Ultimate Harness keeps its native damage type");
        var map = catalog.scenes().stream()
                .filter(m -> m.id() == SCENE)
                .findFirst()
                .orElseThrow();
        var instance = scenes.destination(map.id(), KNIGHT);
        int start = SceneClock.now();
        var actor = new ActorState(
                KNIGHT,
                1001,
                "Fixture",
                0,
                start,
                map.spawnX(),
                map.spawnY(),
                0,
                0,
                0,
                new StarterCatalog.Model("Character/PC/Level", Map.of()));
        // Maskeraith at level 49: all three skills unlocked, power point 3 in every slot. Shadow
        // Cloak then recharges 45 s and its pose clears at 18666 ms.
        var sprite = new TownState.Sprite(
                7,
                "Maskeraith",
                "Masky",
                49,
                0,
                null,
                0,
                0,
                Set.of(),
                null,
                List.of(3, 0, 3, 3, 0, 3, 3, 0, 3),
                Collections.nCopies(3, 0),
                1);
        var harness = new TownState.Harness(1, "Dev/Ultimate Harness");
        var profile = new WorldProfile(
                KNIGHT,
                1,
                1,
                0,
                0,
                1,
                List.of(),
                KnightProgress.RECRUIT,
                new TownState(List.of(), List.of(sprite), 7, List.of(harness), List.of()));
        var member = instance.simulation().join(actor, snapshot -> {});
        try {
            member.combat(WeaponCatalog.load(ContentFixture.path("combat/weapons.tsv")), profile);
            member.equipment(profile);
            member.enter();
            frame(member, start, InputBits.SPRITE_SKILL_2);
            check(member.pet.skill == 2, "the cloak skill starts");
            check(
                    member.pet.nextSkill[1] == start + 9000,
                    "the served deadline is 45 s at the harness's 0.2x, got " + (member.pet.nextSkill[1] - start));
            check(member.pet.clear == start + 18666, "its native pose clears at 18666 ms");
            frame(member, start + 100, 0);
            // One millisecond before the deadline the ring is still spinning and the press is refused.
            frame(member, start + 8999, InputBits.SPRITE_SKILL_2);
            check(
                    member.pet.started == start && member.pet.nextSkill[1] == start + 9000,
                    "a press before the served deadline does not start or re-charge the skill");
            frame(member, start + 9000, 0);
            // At the deadline the client's ring reads zero: it must be usable, even though the
            // previous pose has not cleared yet.
            frame(member, start + 9001, InputBits.SPRITE_SKILL_2);
            check(
                    member.pet.started == start + 9001 && member.pet.skill == 2,
                    "a press at the refreshed deadline starts the skill without waiting for the old pose");
            check(
                    member.pet.nextSkill[1] == start + 18001,
                    "the refreshed cast re-charges all slots from its own start");
        } finally {
            member.close();
        }
        scenes.release(instance, KNIGHT);
        System.out.println("PASS: the Dev/Ultimate Harness serves a 0.2x deadline and a refreshed skill starts"
                + " before the previous pose clears");
    }

    /** Run one input frame through the same order a scene tick uses: movement, then the pet. */
    private static void frame(SceneMembership member, int stamp, int flags) {
        long now = System.nanoTime() / 1_000_000;
        check(member.input(stamp, 0, 0, flags, stamp, stamp, now), "input accepted at " + stamp);
        member.movement.advance(stamp, now);
        member.pet.advance(stamp);
    }
}
