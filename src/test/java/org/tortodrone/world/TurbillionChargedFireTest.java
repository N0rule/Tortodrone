package org.tortodrone.world;

import static org.tortodrone.support.TestWire.check;

import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.FireCatalog;
import org.tortodrone.core.world.KnightCombat;

/** The exported Turbillion charge slash keeps its native slow bullet and timed swirl pull. */
public final class TurbillionChargedFireTest {
    public static void main(String[] args) throws Exception {
        var catalog = FireCatalog.load(org.tortodrone.support.ContentFixture.path("combat/fires.json"));
        var attack = catalog.find("Weapon/Sword/Turbillion", KnightCombat.CHARGED);
        check(
                attack != null && attack.attack().name().equals("Weapon/Sword/Turbillion (Charge)"),
                "Turbillion charged slash exports its native attack");
        check(
                attack.fireRefs().size() == 2
                        && attack.fireRefs().getFirst().action().kind() == FireCatalog.Kind.DAMAGE_REGION
                        && attack.fireRefs().get(1).delay() == 150
                        && attack.fireRefs().get(1).action().kind() == FireCatalog.Kind.EMIT_PROJECTILE,
                "the charged slash damages immediately and emits its projectile 150 ms later");
        var actor = attack.fireRefs().get(1).action().actor();
        check(
                actor != null
                        && actor.nativeType().equals("BULLET")
                        && actor.config().name().equals("Bullet/Sword/Turbillion (Charged)")
                        && actor.fuse() == 1500
                        && Math.abs(actor.speed() - 5f) < .0001f
                        && actor.collisionMask() == 131,
                "the charged bullet keeps its native fuse, speed and collision mask");
        check(actor.timers().size() == 1, "the charged bullet has exactly one native swirl timer");
        var timer = actor.timers().getFirst();
        check(
                timer.delay() == 1000 && timer.interval() == 1000 && timer.limit() == 128,
                "the swirl repeats on the native one second cadence");
        var pulls = timer.action().children();
        check(pulls.size() == 2, "each swirl pulse damages and imparts its impulse");
        check(
                pulls.getFirst().kind() == FireCatalog.Kind.DAMAGE_REGION
                        && pulls.getFirst().config().name().equals("DamageRegionFromPoint"),
                "the first swirl stage damages enemies inside the region");
        check(
                pulls.get(1).kind() == FireCatalog.Kind.IMPULSE_REGION
                        && pulls.get(1).config().name().equals("ImpartImpulse"),
                "the second swirl stage pulls enemies toward the bullet");
        impulse(pulls.getFirst().config(), 5);
        impulse(pulls.get(1).config(), 3);
        System.out.println(
                "PASS: Turbillion's charge bullet keeps its native fuse/speed and both timed swirl impulses");
    }

    private static void impulse(StarterCatalog.Model model, int level) {
        var data = dataValue(model.arguments().get("impulse"), "DamageImpulse");
        var translation = dataValue(field(data, "translation"), "Vector2f");
        check(
                Math.abs((Float) field(translation, "x") + 1.25f) < .0001f
                        && Math.abs((Float) field(translation, "y") + 0.25f) < .0001f
                        && (Integer) field(data, "duration") == 200
                        && (Integer) field(data, "level") == level,
                "the swirl impulse keeps its native direction, duration and level " + level);
    }

    private static FireCatalog.DataValue dataValue(Object value, String type) {
        check(value instanceof FireCatalog.DataValue, "missing " + type + " impulse data");
        var data = (FireCatalog.DataValue) value;
        check(data.type().endsWith(type), type + " impulse keeps its native class");
        return data;
    }

    private static Object field(FireCatalog.DataValue data, String name) {
        return data.fields().stream()
                .filter(field -> field.name().equals(name))
                .findFirst()
                .map(FireCatalog.FieldValue::value)
                .orElseThrow(() -> new AssertionError("missing " + name + " field"));
    }
}
