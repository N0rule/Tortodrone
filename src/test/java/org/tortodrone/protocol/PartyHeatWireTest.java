package org.tortodrone.protocol;

import static org.tortodrone.support.TestWire.check;

import java.util.List;
import org.tortodrone.core.character.ItemCatalog;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.core.party.PartyView;
import org.tortodrone.core.world.SceneHealth;
import org.tortodrone.core.world.SceneStatus;
import org.tortodrone.support.TestWire;

/**
 * Locks the party Heat payload, in particular the {@code lockboxPrizes} field.
 *
 * <p>The stock client's {@code EndOfLevelWindow} builds a bonus prize wheel for any non-null
 * {@code lockboxPrizes} list. Retail sends null on every captured Heat entry, so the codec must
 * write the null marker rather than an empty collection.
 */
public final class PartyHeatWireTest {
    public static void main(String[] args) throws Exception {
        int party = 900;
        int player = 42;
        var knight = new Knight(
                1,
                "Heat",
                "Gear/Helm/Spiral Sallet (Blue)",
                "Gear/Armor/Spiral Culet (Blue)",
                null,
                null,
                "Blue",
                1,
                2,
                0,
                0);
        var profile = new WorldProfile(7, 7, 1, 0, 0, 1, List.of());
        var health = new SceneHealth.State(800, 1000, 0);
        var before = new PartyView.View(
                party,
                1,
                List.of(new PartyView.Participant(player, 7, 0, knight, profile, health, SceneStatus.State.NORMAL, 5f)),
                false,
                false,
                false,
                false);
        var after = new PartyView.View(
                party,
                2,
                List.of(new PartyView.Participant(
                        player, 7, 0, knight, profile, health, SceneStatus.State.NORMAL, 17f)),
                false,
                false,
                false,
                false);

        var wire = new TestWire();
        var in = wire.frame(new SessionCodec(ItemCatalog.starter()).partyChanges(before, after));
        check(wire.type(in).equals(TestWire.NET + "EventNotification"), "party changes notification");
        check(in.readShort() == -1, "notification message id");
        check(wire.type(in).equals(TestWire.DOB + "CompoundEvent"), "compound party change");
        check(in.readInt() == party, "party object identity");
        check(wire.type(in).equals("com.threerings.util.StreamableArrayList"), "event list type");
        check(in.readInt() == 1, "only the changed heat entry is published");
        check(wire.type(in).equals(TestWire.DOB + "EntryUpdatedEvent"), "updated heat entry");
        check(in.readInt() == party, "updated entry party identity");
        check(in.readBoolean() && in.readUTF().equals("heat"), "heat field");
        check(wire.type(in).equals("com.threerings.projectx.dungeon.data.Heat"), "heat entry type");
        check(in.readInt() == player, "heat entry player identity");
        check(in.readFloat() == 17f, "heat amount");
        check(in.readFloat() == 0f, "no promotion amount");
        check(in.readFloat() == 0f, "no safety amount");
        check(!in.readBoolean(), "lockboxPrizes is null so the end-of-level window draws no bonus wheel");
        check(!in.readBoolean(), "no super prize");
        check(!in.readBoolean(), "no gold wheel");
        check(in.readInt() == 0 && in.readInt() == 0, "no watch event pulls");
        check(wire.type(in).equals("com.threerings.projectx.dungeon.data.SafetyReport"), "safety report type");
        for (String deeds : List.of("objectives", "threats")) {
            check(
                    wire.type(in).equals("[Lcom.threerings.projectx.dungeon.data.SafetyReport$Deed;"),
                    deeds + " deed array type");
            check(in.readInt() == 0 && in.readShort() == 0, deeds + " deeds are empty");
        }
        TestWire.end(in);
        System.out.println(
                "PASS: the party Heat entry carries the heat value and a null lockboxPrizes list (no bonus prize wheel)");
    }
}
