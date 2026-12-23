package org.tortodrone.protocol;

import static org.tortodrone.support.TestWire.check;

import java.io.DataInputStream;
import java.util.List;
import java.util.Map;
import org.tortodrone.core.character.ClientFlags;
import org.tortodrone.core.character.ItemCatalog;
import org.tortodrone.core.character.OccupantBadge;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.world.ActorState;
import org.tortodrone.support.TestWire;

/** The occupant badge must follow the stock {@code PlayerObject.Qr()}: the game-master flag wins,
 *  then an admin token with stealth clear shows OOO, otherwise the badge stays normal. Encoding it
 *  from the account role instead left every non-GM at NORMAL and ignored {@code /toggle gm}. */
public final class OccupantBadgeWireTest {
    public static void main(String[] args) throws Exception {
        derivation();
        wire();
        System.out.println("PASS: occupant badges follow PlayerObject.Qr() in the published occupant list");
    }

    private static void derivation() {
        check(
                OccupantBadge.of(ClientFlags.GAME_MASTER_BADGE, 0) == OccupantBadge.GAME_MASTER,
                "the game-master flag alone publishes the GM badge");
        check(
                OccupantBadge.of(ClientFlags.GAME_MASTER_BADGE | ClientFlags.STEALTH, 9) == OccupantBadge.GAME_MASTER,
                "the game-master flag outranks stealth");
        check(
                OccupantBadge.of(0, ClientFlags.TOKEN_ADMIN | ClientFlags.TOKEN_SUPPORT) == OccupantBadge.OOO,
                "an admin token without the badge flag publishes OOO");
        check(
                OccupantBadge.of(ClientFlags.STEALTH, ClientFlags.TOKEN_ADMIN) == OccupantBadge.NORMAL,
                "stealth suppresses the OOO badge");
        check(
                OccupantBadge.of(ClientFlags.INVINCIBLE, 0) == OccupantBadge.NORMAL,
                "unrelated flags keep the normal badge");
        check(
                OccupantBadge.of(0, ClientFlags.TOKEN_SUPPORT) == OccupantBadge.NORMAL,
                "the support token alone is not admin");
    }

    private static void wire() throws Exception {
        var codec = new SceneCodec(new WireContext(), ItemCatalog.starter());
        var gm = actor(1, 1001, ClientFlags.GAME_MASTER_BADGE, OccupantBadge.GAME_MASTER);
        var staff = actor(2, 1002, 0, OccupantBadge.OOO);
        var plain = actor(3, 1003, 0, OccupantBadge.NORMAL);
        var wire = new TestWire();
        DataInputStream in = wire.frame(codec.occupantRoles(77, List.of(gm, staff, plain)));

        check(wire.type(in).equals(TestWire.NET + "EventNotification"), "compound event notification");
        check(in.readShort() == -1, "notification payload");
        check(wire.type(in).equals(TestWire.DOB + "CompoundEvent"), "compound event");
        check(in.readInt() == 77, "event scene oid");
        check(wire.type(in).equals("com.threerings.util.StreamableArrayList"), "entry list");
        check(in.readInt() == 3, "one entry per occupant");
        for (int expected : new int[] {2, 3, 0}) {
            check(wire.type(in).equals(TestWire.DOB + "EntryUpdatedEvent"), "entry updated");
            check(in.readInt() == 77, "entry scene oid");
            check(in.readBoolean() && in.readUTF().equals("occupantInfo"), "occupant field");
            check(wire.type(in).equals("com.threerings.projectx.data.ProjectXOccupantInfo"), "occupant info");
            check(in.readBoolean(), "occupant present");
            in.readInt(); // client oid
            check(wire.type(in).equals("com.threerings.util.Name"), "occupant name");
            check(in.readBoolean(), "name present");
            in.readUTF();
            in.readByte(); // tab
            in.readInt(); // actor oid
            check(wire.type(in).equals("com.threerings.projectx.data.PlayerObject$Type"), "badge type");
            check((in.readByte() & 0xff) == expected, "published badge matches PlayerObject.Qr()");
            in.readInt(); // color
            in.readShort(); // rank
            check(wire.type(in).equals("com.threerings.projectx.data.ProjectXCodes$PrestigeRank"), "prestige rank");
            in.readByte();
            in.readInt();
        }
        check(in.available() == 0, "the frame decodes exactly");
    }

    private static ActorState actor(int id, int clientOid, int flags, OccupantBadge badge) {
        return new ActorState(
                id,
                clientOid,
                "Fixture" + id,
                256,
                1,
                0f,
                0f,
                0f,
                0f,
                flags,
                0,
                0,
                new StarterCatalog.Model("Character/PC/Default", Map.of()),
                badge == OccupantBadge.GAME_MASTER,
                null,
                null,
                null,
                null,
                null,
                null,
                badge);
    }
}
