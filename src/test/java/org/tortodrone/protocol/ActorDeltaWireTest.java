package org.tortodrone.protocol;

import static org.tortodrone.support.TestWire.check;

import java.io.DataInputStream;
import java.util.List;
import java.util.Map;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.core.world.KnightCombat;
import org.tortodrone.core.world.SceneEntityState;
import org.tortodrone.core.world.ScenePickupState;
import org.tortodrone.support.TestWire;

/** ReflectiveDelta streams every mutable non-primitive field as a generic object: a class code
 *  plus the value, or a two-byte zero for null. A declared String field on the create stream is
 *  instead a one-byte present flag plus UTF. Mixing the two desynchronizes the actor delta and
 *  disconnects the stock client on scene entry, so the shield strings must use generic objects. */
public final class ActorDeltaWireTest {
    public static void main(String[] args) throws Exception {
        checkDelta("Iron Shield", "Iron Shield Costume");
        checkDelta(null, null);
        checkPickupDelta();
        System.out.println("PASS: actor deltas stream Dungeoneer shields and Pickup int arrays as generic objects");
    }

    private static void checkDelta(String shield, String shieldCostume) throws Exception {
        var wire = new TestWire();
        var config = new StarterCatalog.Model("Fixture", Map.of());
        var baseline =
                new ActorState(1, 1002, "Knight", 0, 100, 1f, 2f, 0f, 0f, 0, 0, 100, config, false, null, null, null);
        var updated = new ActorState(
                1,
                1002,
                "Knight",
                0,
                100,
                1.5f,
                2.5f,
                0f,
                0f,
                0,
                0,
                100,
                config,
                false,
                new KnightCombat.State(null, shield, shieldCostume, 0, 0, 0, 0, null),
                null,
                null);
        var in = wire.frame(new SessionCodec()
                .sceneDelta(
                        1002,
                        9,
                        7,
                        (short) 5,
                        1,
                        1234,
                        (short) 50,
                        List.of(),
                        List.of(updated),
                        new int[0],
                        Map.of(1, baseline),
                        true,
                        List.of(),
                        List.of()));
        check(
                wire.type(in).equals(TestWire.NET + "EventNotification") && in.readShort() == -1,
                "event notification envelope");
        check(
                wire.type(in).equals("com.threerings.tudey.dobj.SceneDeltaEvent") && in.readInt() == 1002,
                "scene delta target");
        in.readInt();
        in.readInt();
        in.readShort();
        in.readInt();
        in.readInt();
        in.readShort(); // scene, acknowledge, ping, reference, timestamp, elapsed
        check(in.readShort() == 0, "no added actors");
        check(
                wire.type(in).equals("[Lcom.threerings.tudey.dobj.ActorDelta;") && in.readInt() == 1,
                "one updated actor delta");
        check(in.readShort() == 1 && in.readUnsignedByte() == 1, "delta null mask marks the single entry");
        check(in.readInt() == 1, "delta actor id");
        check(wire.type(in).equals("com.threerings.projectx.dungeon.data.actor.Dungeoneer"), "delta class");
        byte[] mask = new byte[9];
        in.readFully(mask);
        check(
                mask[0] == (byte) 0xdc
                        && mask[1] == 0x01
                        && mask[2] == 0
                        && mask[3] == 0
                        && mask[4] == 0
                        && mask[5] == (byte) 0xce
                        && mask[6] == 0x07
                        && mask[7] == 0x03
                        && mask[8] == (byte) 0xd0,
                "combat-only delta mask");
        check(
                wire.type(in).equals("com.threerings.math.Vector2f")
                        && in.readFloat() == 1.5f
                        && in.readFloat() == 2.5f,
                "delta translation");
        check(in.readFloat() == 0f, "delta rotation");
        check(in.readInt() == 0, "delta flags");
        check(in.readFloat() == 0f, "delta direction");
        check(in.readInt() == 0 && in.readInt() == 100, "delta activity and start stamp");
        check(in.readShort() == 0, "no weapon");
        checkGenericString(wire, in, shield, "shield");
        checkGenericString(wire, in, shieldCostume, "shield costume");
        check(in.readInt() == 0 && in.readInt() == -300000, "shield regen and hit stamps");
        check(in.readFloat() == 0f && in.readInt() == 0, "shield health and maximum");
        check(in.readShort() == 0, "no impulse");
        check(in.readInt() == 0 && in.readInt() == 0 && in.readInt() == 0, "chain and dodge state");
        for (int i = 0; i < 2; i++) {
            check(
                    wire.type(in).equals("com.threerings.projectx.item.data.ImmutableEquipmentModifiers"),
                    "modifier record");
            check(
                    in.readFloat() == 0f && in.readFloat() == 0f && in.readFloat() == 0f && in.readFloat() == 0f,
                    "zero modifiers");
        }
        check(in.readBoolean() && in.readInt() == 0, "no removed actors");
        check(in.readShort() == 0, "no effects");
        TestWire.end(in);
    }

    private static void checkGenericString(TestWire wire, DataInputStream in, String expected, String label)
            throws Exception {
        if (expected == null) {
            check(in.readShort() == 0, label + " null is a generic object null");
        } else {
            check(
                    wire.type(in).equals("java.lang.String") && in.readUTF().equals(expected),
                    label + " class code and UTF");
        }
    }

    private static void checkPickupDelta() throws Exception {
        var wire = new TestWire();
        var config = new StarterCatalog.Model("Fixture", Map.of());
        var baseline = new ActorState(
                2,
                1002,
                "Capsule",
                0,
                100,
                1f,
                2f,
                0f,
                0f,
                0,
                0,
                100,
                config,
                false,
                null,
                null,
                new SceneEntityState("Pickup", Integer.MAX_VALUE, 0, 0, 1f, 0, 0, 0, 0, null),
                null,
                null,
                null);
        var updated = new ActorState(
                2,
                1002,
                "Capsule",
                0,
                100,
                1f,
                2f,
                0f,
                0f,
                0,
                0,
                100,
                config,
                false,
                null,
                null,
                new SceneEntityState(
                        "Pickup",
                        Integer.MAX_VALUE,
                        0,
                        0,
                        1f,
                        0,
                        0,
                        0,
                        0,
                        null,
                        null,
                        org.tortodrone.core.world.SceneStatus.State.NORMAL,
                        0,
                        0,
                        false,
                        new ScenePickupState(7, 3)),
                null,
                null,
                null);
        var in = wire.frame(new SessionCodec()
                .sceneDelta(
                        1002,
                        9,
                        7,
                        (short) 5,
                        1,
                        1234,
                        (short) 50,
                        List.of(),
                        List.of(updated),
                        new int[0],
                        Map.of(2, baseline),
                        true,
                        List.of(),
                        List.of()));
        wire.type(in);
        in.readShort();
        wire.type(in);
        in.readInt();
        in.readInt();
        in.readInt();
        in.readShort();
        in.readInt();
        in.readInt();
        in.readShort(); // envelope and header
        check(in.readShort() == 0, "no added actors");
        check(wire.type(in).equals("[Lcom.threerings.tudey.dobj.ActorDelta;") && in.readInt() == 1, "one delta");
        check(in.readShort() == 1 && in.readUnsignedByte() == 1, "delta null mask");
        check(in.readInt() == 2, "pickup actor id");
        check(wire.type(in).equals("com.threerings.projectx.dungeon.data.actor.Pickup"), "pickup delta class");
        check(in.readUnsignedByte() == 0x7e, "pickup delta mask");
        check(in.readInt() == Integer.MAX_VALUE, "pickup destroyed stamp");
        check(
                wire.type(in).equals("com.threerings.math.Vector2f") && in.readFloat() == 1f && in.readFloat() == 2f,
                "pickup translation");
        check(in.readFloat() == 0f && in.readInt() == 0, "pickup rotation and flags");
        check(in.readShort() == 0, "null player oids is a generic object null");
        check(
                wire.type(in).equals("[I") && in.readInt() == 2 && in.readInt() == 7 && in.readInt() == 3,
                "activation int array streams as a generic [I object");
        check(in.readBoolean() && in.readInt() == 0, "no removed actors");
        check(in.readShort() == 0, "no effects");
        TestWire.end(in);
    }
}
