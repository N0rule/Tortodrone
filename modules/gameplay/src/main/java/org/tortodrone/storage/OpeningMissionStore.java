package org.tortodrone.storage;

import java.io.*;
import java.sql.*;
import java.util.*;
import org.tortodrone.character.*;
import org.tortodrone.core.character.ItemCatalog;
import org.tortodrone.core.character.KnightMemory;
import org.tortodrone.core.character.KnightObjective;
import org.tortodrone.core.character.OpeningCompletion;
import org.tortodrone.core.character.OpeningMission;
import org.tortodrone.core.character.StarterCatalog;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.core.mission.MissionCatalog;
import org.tortodrone.core.mission.MissionSchedule;
import org.tortodrone.core.town.TownCatalog;

/** Authenticated, atomic story-mission settlement. Only production scene/conversation terminal
 * handlers may call complete; there is no client completion RPC. Uses the existing schema. */
public final class OpeningMissionStore {
    private final Database database;
    private final TownStore inventory;
    private final TownCatalog town;
    private final MissionCatalog missions;
    private final ItemCatalog items;
    private final java.util.function.LongSupplier clock;

    public OpeningMissionStore(Database database, ItemCatalog items, TownCatalog town, MissionCatalog missions) {
        this(database, items, town, missions, System::currentTimeMillis);
    }

    /** Settlement clock seam: production uses the wall clock; deterministic tests pin the day. */
    public OpeningMissionStore(
            Database database,
            ItemCatalog items,
            TownCatalog town,
            MissionCatalog missions,
            java.util.function.LongSupplier clock) {
        this.database = database;
        this.town = Objects.requireNonNull(town);
        this.items = Objects.requireNonNull(items);
        this.missions = missions == null ? MissionCatalog.empty() : missions;
        this.clock = Objects.requireNonNull(clock);
        inventory = new TownStore(database, items, town);
    }

    /** {@code first} marks a paid settlement (replays return the stored receipt unpaid);
     *  {@code replaced} marks a receipt the knight already held, so the client must update
     *  its own {@code completedMissions} entry instead of adding a duplicate. */
    public record Settlement(
            WorldProfile profile,
            OpeningCompletion completion,
            boolean first,
            boolean replaced,
            Set<String> memories,
            Map<String, KnightObjective.State> objectives) {
        public Settlement {
            memories = Set.copyOf(memories);
            objectives = Map.copyOf(objectives);
        }
    }

    private static String prefix(int world) {
        return "world." + world + ".mission.";
    }

    private static String comlinkPrefix(int world) {
        return "world." + world + ".comlink.";
    }

    public Map<String, OpeningCompletion> load(int account, int knight, long auth) throws IOException {
        requireAuth(auth);
        return database.read(c -> {
            c.setAutoCommit(false);
            var profile = WorldProfiles.load(c, account, knight, auth);
            var result = load(c, profile.worldId());
            c.commit();
            return result;
        });
    }

    private static Map<String, OpeningCompletion> load(Connection c, int world) throws SQLException, IOException {
        var result = new TreeMap<String, OpeningCompletion>();
        String prefix = prefix(world);
        try (var s = c.prepareStatement("SELECT key,value FROM metadata WHERE key LIKE ?")) {
            s.setString(1, prefix + "%");
            try (var rows = s.executeQuery()) {
                while (rows.next()) {
                    String missionId = rows.getString(1).substring(prefix.length());
                    try {
                        if (!missionId.matches("[a-z][a-z0-9_]{0,127}")) throw new IllegalArgumentException();
                        String[] value = rows.getString(2).split(":", -1);
                        if (value.length != 2) throw new IllegalArgumentException();
                        result.put(
                                missionId,
                                new OpeningCompletion(
                                        missionId, Long.parseLong(value[0]), value[1].isEmpty() ? null : value[1]));
                    } catch (RuntimeException invalid) {
                        throw new IOException("Invalid stored mission receipt", invalid);
                    }
                }
            }
        }
        return Collections.unmodifiableMap(result);
    }

    /** Opening comlinks already delivered to this knight; unlike {@link #load}, no receipt is implied. */
    public Set<String> deliveredComlinks(int account, int knight, long auth) throws IOException {
        requireAuth(auth);
        return database.read(c -> {
            c.setAutoCommit(false);
            var profile = WorldProfiles.load(c, account, knight, auth);
            var result = new TreeSet<String>();
            String prefix = comlinkPrefix(profile.worldId());
            try (var s = c.prepareStatement("SELECT key FROM metadata WHERE key LIKE ?")) {
                s.setString(1, prefix + "%");
                try (var rows = s.executeQuery()) {
                    while (rows.next()) {
                        String missionId = rows.getString(1).substring(prefix.length());
                        if (!missionId.matches("[a-z][a-z0-9_]{0,127}"))
                            throw new IOException("Invalid stored comlink delivery");
                        result.add(missionId);
                    }
                }
            }
            c.commit();
            return Collections.unmodifiableSet(result);
        });
    }

    /** Record one opening comlink as seen, so a later session does not auto-open it again. */
    public void delivered(int account, int knight, long auth, String missionId) throws IOException {
        requireAuth(auth);
        if (missionId == null || !missionId.matches("[a-z][a-z0-9_]{0,127}"))
            throw new IOException("Invalid comlink mission");
        database.write(c -> {
            var profile = WorldProfiles.load(c, account, knight, auth);
            if (profile.accountId() != account || profile.knightId() != knight)
                throw new IOException("Invalid comlink owner");
            try (var s = c.prepareStatement(
                    "INSERT INTO metadata(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value")) {
                s.setString(1, comlinkPrefix(profile.worldId()) + missionId);
                s.setString(2, "1");
                s.executeUpdate();
            }
            return null;
        });
    }

    public Settlement complete(
            int account, int knight, long auth, WorldProfile expected, String missionId, String difficulty)
            throws IOException {
        return complete(account, knight, auth, expected, missionId, difficulty, 0, null, 0);
    }
    /** The scene supplies collected heat, never the client. The receipt covers heat and rewards. */
    public Settlement complete(
            int account,
            int knight,
            long auth,
            WorldProfile expected,
            String missionId,
            String difficulty,
            float floorHeat)
            throws IOException {
        return complete(account, knight, auth, expected, missionId, difficulty, floorHeat, null, 0);
    }
    /** The NextFloor settlement runs while the solo-gate and scene monitors are held; the
     *  writer handoff is bounded so a stalled writer cannot hold the scene indefinitely.
     *  A refusal happens before the transaction starts and the owned ride stays retryable. */
    public Settlement completeUnderLock(
            int account,
            int knight,
            long auth,
            WorldProfile expected,
            String missionId,
            String difficulty,
            float floorHeat)
            throws IOException {
        return completeUnderLock(account, knight, auth, expected, missionId, difficulty, floorHeat, null);
    }

    /** A carried mineral deposits its inventory item in the same transaction as the receipt, so
     *  a crash cannot pay the mission without the deposit or the deposit twice. */
    public Settlement completeUnderLock(
            int account,
            int knight,
            long auth,
            WorldProfile expected,
            String missionId,
            String difficulty,
            float floorHeat,
            org.tortodrone.core.world.MineralCarry mineral)
            throws IOException {
        return complete(
                account,
                knight,
                auth,
                expected,
                missionId,
                difficulty,
                floorHeat,
                mineral,
                Database.LOCKED_WRITE_TIMEOUT_MILLIS);
    }

    private <T> T write(long timeoutMillis, Database.Work<T> work) throws IOException {
        return timeoutMillis > 0 ? database.writeBounded(timeoutMillis, work) : database.write(work);
    }

    private Settlement complete(
            int account,
            int knight,
            long auth,
            WorldProfile expected,
            String missionId,
            String difficulty,
            float floorHeat,
            org.tortodrone.core.world.MineralCarry mineral,
            long timeoutMillis)
            throws IOException {
        requireAuth(auth);
        Objects.requireNonNull(missionId);
        Objects.requireNonNull(expected);
        MissionCatalog.Entry mission = missions.mission(missionId);
        if (mission == null || !mission.rankMission()) throw new IOException("Unknown rank mission");
        boolean gate = mission.requirement().type().equals("gate");
        if (!Float.isFinite(floorHeat) || floorHeat < 0 || floorHeat > 1_000_000 || floorHeat > 0 && !gate)
            throw new IOException("Invalid mission floor heat");
        if (expected.accountId() != account || expected.knightId() != knight)
            throw new IOException("Invalid mission owner");
        if (gate != (difficulty != null)) throw new IOException("Invalid mission difficulty");
        return write(timeoutMillis, c -> {
            var profile = WorldProfiles.load(c, account, knight, auth);
            if (profile.worldId() != expected.worldId()) throw new IOException("Mission world ownership changed");
            var completed = load(c, profile.worldId());
            var receipt = completed.get(missionId);
            if (receipt != null) {
                // Archive rank repeat: a higher gate band updates the stored band without paying
                // again; a lower or equal band leaves the stored receipt untouched.
                if (gate && difficulty != null && difficultyBand(difficulty) > difficultyBand(receipt.difficulty())) {
                    receipt = new OpeningCompletion(missionId, Math.max(1, System.currentTimeMillis()), difficulty);
                    try (var s = c.prepareStatement("UPDATE metadata SET value=? WHERE key=?")) {
                        s.setString(1, receipt.completed() + ":" + difficulty);
                        s.setString(2, prefix(profile.worldId()) + missionId);
                        if (s.executeUpdate() != 1) throw new IOException("Mission receipt changed");
                    }
                }
                // A replayed settlement still deposits what the knight carried up the elevator.
                if (mineral != null) {
                    inventory.create(c, profile, mineral.inventory(), mineral.count(), false, 0, 0, List.of());
                    profile = WorldProfiles.load(c, account, knight, auth);
                }
                return new Settlement(
                        profile,
                        receipt,
                        false,
                        true,
                        KnightMemories.load(c, profile.worldId()),
                        KnightObjectives.load(c, profile.worldId()));
            }
            if (profile.revision() != expected.revision()
                    || !missions.eligible(missionId, profile.progress(), completed.keySet()))
                throw new IOException("Mission eligibility or revision changed");
            receipt = new OpeningCompletion(missionId, Math.max(1, System.currentTimeMillis()), difficulty);
            var memories = KnightMemories.load(c, profile.worldId());
            var objectives = KnightObjectives.load(c, profile.worldId());
            if (missionId.equals("securing_camp")) {
                if (!memories.contains("talkedRhendonRC")) throw new IOException("Rhendon briefing has not started");
                memories = KnightMemories.apply(
                        c, profile.worldId(), memories, List.of(new KnightMemory("talkto_rhendon_icon", false)));
                objectives = KnightObjectives.apply(
                        c, profile.worldId(), objectives, List.of(new KnightObjective("findRhendon", null)));
            }
            // Rewards are the stock reward table's own concrete entries; variants are explicit
            // names and are never sampled or invented at presentation time. Heat belongs to the
            // equipment carried through the floor, not the newly granted mission reward.
            if (floorHeat > 0) TownStore.applyHeat(c, profile, town, floorHeat);
            for (var grant : missions.grants(missionId))
                inventory.create(
                        c,
                        profile,
                        grant.config(),
                        grant.count(),
                        grant.locked(),
                        0,
                        0,
                        grant.variants().stream()
                                .map(name -> new StarterCatalog.Model(name, Map.of()))
                                .toList());
            // The carried mineral is deposited before the settlement transaction commits, so the
            // reloaded profile pays it exactly once with the receipt.
            if (mineral != null)
                inventory.create(c, profile, mineral.inventory(), mineral.count(), false, 0, 0, List.of());
            int prestige = missions.prestige(missionId);
            long total = (long) profile.progress().prestige() + prestige;
            if (total > Integer.MAX_VALUE) throw new IOException("Prestige limit reached");
            var afterCompletion = new TreeSet<>(completed.keySet());
            afterCompletion.add(missionId);
            int[] promoted = missions.promotionFor(profile.progress(), afterCompletion);
            try (var s = c.prepareStatement(
                    "INSERT INTO metadata(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value")) {
                put(
                        s,
                        prefix(profile.worldId()) + missionId,
                        receipt.completed() + ":" + (difficulty == null ? "" : difficulty));
                if (promoted != null)
                    put(s, WorldProfiles.progressKey(profile.worldId(), "rank"), promoted[0] * 10 + promoted[1]);
                put(s, WorldProfiles.progressKey(profile.worldId(), "prestige"), total);
                var opening = OpeningMission.byId(missionId);
                if (opening != null)
                    writeOpeningProgress(
                            s, profile.worldId(), opening, profile.progress().openingStage());
            }
            try (var s = c.prepareStatement(
                    "UPDATE world_characters SET state_revision=state_revision+1 WHERE world_id=? AND account_id=? AND knight_id=? AND state_revision=?")) {
                s.setInt(1, profile.worldId());
                s.setInt(2, account);
                s.setInt(3, knight);
                s.setLong(4, profile.revision());
                if (s.executeUpdate() != 1) throw new IOException("Mission revision changed");
            }
            return firstSettlement(c, account, knight, auth, receipt, false, memories, objectives);
        });
    }
    /** First completion only: every native receipt it qualifies. */
    private Settlement firstSettlement(
            Connection c,
            int account,
            int knight,
            long auth,
            OpeningCompletion receipt,
            boolean replaced,
            Set<String> memories,
            Map<String, KnightObjective.State> objectives)
            throws SQLException, IOException {
        var after = WorldProfiles.load(c, account, knight, auth);
        after = AccountAchievements.reconcile(
                c, after, items, after.progress().tutorialComplete() ? 32 : 0, System.currentTimeMillis());
        return new Settlement(after, receipt, true, replaced, memories, objectives);
    }

    private static int difficultyBand(String difficulty) {
        return difficulty == null ? -1 : List.of("EASY", "MEDIUM", "HARD").indexOf(difficulty);
    }
    /** Archive mission-service id 1: consume exactly the exchange ingredient list, then pay the
     * first-completion reward bands and store the MEDIUM row an exchange carries. A rank exchange
     * that has already been paid cannot be turned in again. */
    public Settlement exchange(
            int account, int knight, long auth, WorldProfile expected, String missionId, long[] itemIds)
            throws IOException {
        requireAuth(auth);
        Objects.requireNonNull(missionId);
        Objects.requireNonNull(expected);
        Objects.requireNonNull(itemIds);
        if (itemIds.length > 64) throw new IOException("m.internal_error");
        MissionCatalog.Entry mission = missions.mission(missionId);
        if (mission == null || !mission.exchange()) throw new IOException("Unknown exchange mission");
        if (expected.accountId() != account || expected.knightId() != knight)
            throw new IOException("Invalid mission owner");
        long now = Math.max(1, clock.getAsLong());
        return database.write(c -> {
            var profile = WorldProfiles.load(c, account, knight, auth);
            if (profile.worldId() != expected.worldId()) throw new IOException("Mission world ownership changed");
            var completed = load(c, profile.worldId());
            var stored = completed.get(missionId);
            if (profile.revision() != expected.revision())
                throw new IOException("Mission eligibility or revision changed");
            if (mission.prestigeMission()) {
                if (!missions.dailyAvailable(missionId, profile.progress(), completed.keySet(), now))
                    throw new IOException("m.elig_not");
                if (stored != null
                        && (mission.onceOnly()
                                || mission.daily() && stored.completed() >= MissionSchedule.dayStart(now)))
                    throw new IOException("m.elig_not");
            } else if (stored != null || !missions.eligible(missionId, profile.progress(), completed.keySet())) {
                throw new IOException("Mission eligibility or revision changed");
            }
            // The stock client seeds its daily pool with PlayerObject.knightId, which Tortodrone
            // publishes as the knight's global world id, not the per-account roster id.
            var ingredients = mission.requirement().type().equals("choose_exchange")
                    ? missions.dailyIngredients(missionId, profile.worldId(), now)
                    : mission.requirement().ingredients();
            if (ingredients == null) throw new IOException("Unknown exchange mission");
            var deletes = verifyExchangeItems(profile, ingredients, itemIds);
            var receipt = new OpeningCompletion(missionId, now, "MEDIUM");
            var memories = KnightMemories.load(c, profile.worldId());
            var objectives = KnightObjectives.load(c, profile.worldId());
            for (var use : deletes.entrySet()) TownLedger.consume(c, profile, use.getKey(), use.getValue());
            for (var grant : missions.grants(missionId))
                inventory.create(
                        c,
                        profile,
                        grant.config(),
                        grant.count(),
                        grant.locked(),
                        0,
                        0,
                        grant.variants().stream()
                                .map(name -> new StarterCatalog.Model(name, Map.of()))
                                .toList());
            int prestige = missions.prestige(missionId);
            long total = (long) profile.progress().prestige() + prestige;
            if (total > Integer.MAX_VALUE) throw new IOException("Prestige limit reached");
            var afterCompletion = new TreeSet<>(completed.keySet());
            afterCompletion.add(missionId);
            int[] promoted = missions.promotionFor(profile.progress(), afterCompletion);
            try (var s = c.prepareStatement(
                    "INSERT INTO metadata(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value")) {
                put(s, prefix(profile.worldId()) + missionId, receipt.completed() + ":MEDIUM");
                if (promoted != null)
                    put(s, WorldProfiles.progressKey(profile.worldId(), "rank"), promoted[0] * 10 + promoted[1]);
                put(s, WorldProfiles.progressKey(profile.worldId(), "prestige"), total);
                var opening = OpeningMission.byId(missionId);
                if (opening != null)
                    writeOpeningProgress(
                            s, profile.worldId(), opening, profile.progress().openingStage());
            }
            try (var s = c.prepareStatement(
                    "UPDATE world_characters SET state_revision=state_revision+1 WHERE world_id=? AND account_id=? AND knight_id=? AND state_revision=?")) {
                s.setInt(1, profile.worldId());
                s.setInt(2, account);
                s.setInt(3, knight);
                s.setLong(4, profile.revision());
                if (s.executeUpdate() != 1) throw new IOException("Mission revision changed");
            }
            return firstSettlement(c, account, knight, auth, receipt, stored != null, memories, objectives);
        });
    }
    /** MissionManager.verifyExchangeItems over the served exchanges: every handed item must
     *  exist, be unequipped and non-permanent, be used once, match a still-open demanded
     *  ingredient and cover as much of that demand as its stack holds. The stock client sends
     *  whole stacks until each ingredient's count is met, so split stacks leave their remainder. */
    private static Map<Long, Integer> verifyExchangeItems(
            WorldProfile profile, List<MissionCatalog.Ingredient> ingredients, long[] itemIds) throws IOException {
        var need = new int[ingredients.size()];
        for (int i = 0; i < need.length; i++) need[i] = ingredients.get(i).count();
        var deletes = new LinkedHashMap<Long, Integer>();
        var used = new LinkedHashSet<Long>();
        for (long id : itemIds) {
            if (!used.add(id)) throw new IOException("m.internal_error");
            var item = profile.items().stream()
                    .filter(i -> i.id() == id)
                    .findFirst()
                    .orElseThrow(() -> new IOException("m.internal_error"));
            if (item.equippedSlot() != null || item.permanent() || item.count() < 1)
                throw new IOException("m.internal_error");
            int row = -1;
            for (int i = 0; i < need.length; i++)
                if (need[i] > 0 && ingredients.get(i).item().equals(item.config())) {
                    row = i;
                    break;
                }
            if (row < 0) throw new IOException("m.internal_error");
            int take = Math.min(item.count(), need[row]);
            need[row] -= take;
            deletes.put(id, take);
        }
        for (int remaining : need) if (remaining > 0) throw new IOException("m.internal_error");
        return deletes;
    }

    private static void requireAuth(long auth) throws IOException {
        if (auth < 1) throw new IOException("Authenticated mission owner required");
    }

    /** Advance the authored opening checkpoint once, never rewinding a grandfathered or
     *  later-stage Haven knight back into an earlier camp scene. */
    private static void writeOpeningProgress(PreparedStatement s, int worldId, OpeningMission opening, int currentStage)
            throws SQLException {
        if (currentStage < 0 || currentStage >= opening.nextStage()) return;
        put(s, "world." + worldId + ".opening-stage", opening.nextStage());
        if (opening.nextStage() != opening.stage())
            put(s, "world." + worldId + ".last-town-scene", opening.nextStage() == 2 ? 218 : 1);
    }

    private static void put(PreparedStatement s, String key, Object value) throws SQLException {
        s.setString(1, key);
        s.setObject(2, value);
        s.executeUpdate();
    }

    static void clean(Connection c) throws SQLException {
        try (var s = c.createStatement()) {
            s.executeUpdate(
                    "DELETE FROM metadata WHERE key LIKE 'world.%.mission.%' AND NOT EXISTS(SELECT 1 FROM world_characters w WHERE metadata.key LIKE 'world.'||w.world_id||'.mission.%')");
            s.executeUpdate(
                    "DELETE FROM metadata WHERE key LIKE 'world.%.comlink.%' AND NOT EXISTS(SELECT 1 FROM world_characters w WHERE metadata.key LIKE 'world.'||w.world_id||'.comlink.%')");
        }
    }
}
