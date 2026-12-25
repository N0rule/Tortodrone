package org.tortodrone.storage;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.*;
import java.util.*;
import org.tortodrone.account.Passwords;
import org.tortodrone.character.CharacterStore;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.OpeningCompletion;
import org.tortodrone.resources.ContentManager;

/** A repeated rank card starts again but pays its grants and prestige only once. */
public final class MissionReplayStoreTest {
    public static void main(String[] args) throws Exception {
        var content = ContentManager.load(Path.of("."));
        Path home = Files.createTempDirectory("tortodrone-mission-replay-");
        try {
            var db = new Database(home, true);
            int account = db.create("ReplayOwner", new Passwords.Protection(new byte[16], new byte[32]), false);
            var owner = new CharacterStore(db, account, "ReplayOwner", content.items());
            var knight = owner.createForOpening(knight("Replay-Knight"), 1);
            var seed = owner.worldProfile(knight.name(), 1);
            int world = seed.worldId();
            db.write(c -> {
                try (var s = c.prepareStatement(
                        "INSERT INTO metadata(key,value) VALUES(?,32) ON CONFLICT(key) DO UPDATE SET value=32")) {
                    s.setString(1, "knight.progress." + world + ".rank");
                    s.executeUpdate();
                }
                return null;
            });
            var store = owner.services().openingMissions(content.town(), content.missions());
            var before = owner.worldProfile(knight.name(), 1);

            var first = store.complete(account, knight.id(), 1, before, "shadow_beast", "EASY", 0);
            var after = first.profile();
            check(
                    first.first()
                            && !first.replaced()
                            && after.progress().prestige()
                                    == before.progress().prestige()
                                            + content.missions().prestige("shadow_beast")
                            && after.revision() == before.revision() + 1,
                    "a first rank completion pays its grants and prestige");
            var grant = content.missions().grants("shadow_beast").getFirst();
            check(
                    count(after, grant.config()) == count(before, grant.config()) + grant.count(),
                    "the first completion grants the stock reward");
            int prestige = after.progress().prestige();
            var repeat = store.complete(account, knight.id(), 1, after, "shadow_beast", "EASY", 0);
            check(
                    !repeat.first()
                            && repeat.replaced()
                            && repeat.profile().equals(after)
                            && repeat.profile().progress().prestige() == prestige
                            && count(repeat.profile(), grant.config()) == count(after, grant.config()),
                    "a repeated gate mission refreshes its receipt without paying again");
            var hard = store.complete(account, knight.id(), 1, after, "shadow_beast", "HARD", 0);
            check(
                    !hard.first()
                            && hard.replaced()
                            && hard.completion().difficulty().equals("HARD")
                            && hard.profile().equals(after)
                            && store.load(account, knight.id(), 1)
                                    .get("shadow_beast")
                                    .difficulty()
                                    .equals("HARD"),
                    "a harder replay upgrades only the stored band");

            var talkBefore = owner.worldProfile(knight.name(), 1);
            var talk = store.complete(account, knight.id(), 1, talkBefore, "reporting_duty", null);
            check(
                    talk.first()
                            && !talk.replaced()
                            && talk.completion().difficulty() == null
                            && talk.profile().progress().prestige()
                                    == talkBefore.progress().prestige()
                                            + content.missions().prestige("reporting_duty"),
                    "a first conversation mission completes once");
            OpeningCompletion receipt = talk.completion();
            var talkRepeat = store.complete(account, knight.id(), 1, talk.profile(), "reporting_duty", null);
            check(
                    !talkRepeat.first()
                            && talkRepeat.replaced()
                            && talkRepeat.profile().equals(talk.profile())
                            && talkRepeat.completion().equals(receipt),
                    "a repeated conversation mission keeps the stored receipt and pays nothing");
        } finally {
            try (var paths = Files.walk(home)) {
                for (var p : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
        System.out.println(
                "PASS: repeatable rank cards refresh their receipt with replaced=true while grants and prestige pay once (gate and conversation)");
    }

    private static int count(org.tortodrone.core.character.WorldProfile p, String config) {
        return p.items().stream()
                .filter(i -> i.config().equals(config))
                .mapToInt(org.tortodrone.core.character.WorldProfile.Item::count)
                .sum();
    }

    private static Knight knight(String name) {
        return new Knight(
                0,
                name,
                "Gear/Helm/Spiral Sallet (Blue)",
                "Gear/Armor/Spiral Culet (Blue)",
                null,
                null,
                "Blue",
                1,
                2,
                0,
                0);
    }
}
