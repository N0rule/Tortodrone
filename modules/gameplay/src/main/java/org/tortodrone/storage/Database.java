package org.tortodrone.storage;

import java.io.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.tortodrone.account.Passwords;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.WorldProfile;

/** Game-store facade: repositories over a {@link StorageEngine}. Transactions are short;
 *  password derivation runs outside them. */
public final class Database {
    public static final int SCHEMA_VERSION = SchemaMigrations.LATEST;
    public static final int APPLICATION_ID = SchemaMigrations.APPLICATION_ID;

    public static final class KnightNameInUse extends IOException {
        KnightNameInUse(SQLException cause) {
            super("That knight name is already in use", cause);
        }
    }

    public record Diagnostics(
            long operations, long slowOperations, long failures, long rollbacks, long maximumMillis) {}
    /** Storage series required by the Phase 4 contract; counters never change write behaviour. */
    public record StorageMetrics(
            long busyErrors,
            long expiryRuns,
            long expiryNanos,
            long checkpoints,
            long checkpointNanos,
            long walBytes,
            long durationP50Micros,
            long durationP99Micros) {}

    public static Diagnostics diagnostics() {
        return new Diagnostics(
                StorageTelemetry.operations(),
                StorageTelemetry.slow(),
                StorageTelemetry.failures(),
                StorageTelemetry.rollbacks(),
                StorageTelemetry.maximum());
    }

    public StorageMetrics storageMetrics() {
        return new StorageMetrics(
                StorageTelemetry.busyErrors(),
                StorageTelemetry.expiryRuns(),
                StorageTelemetry.expiryNanos(),
                StorageTelemetry.checkpoints(),
                StorageTelemetry.checkpointNanos(),
                walBytes(),
                StorageTelemetry.percentile(.50),
                StorageTelemetry.percentile(.99));
    }

    private final SqliteStorage storage;
    private final AccountRepository accounts;
    private final RosterRepository roster;
    private final WorldRepository worlds;
    private final PreferenceRepository preferences;

    @FunctionalInterface
    public interface Work<T> extends StorageEngine.Work<T> {}

    public interface Observer extends StorageEngine.Observer {}

    /** Queue-wait ceiling for a write issued while a scene or party monitor is held. */
    public static final long LOCKED_WRITE_TIMEOUT_MILLIS = SqliteStorage.LOCKED_WRITE_TIMEOUT_MILLIS;

    public Database(Path directory, boolean deploymentLocked) throws IOException {
        storage = new SqliteStorage(directory, deploymentLocked);
        accounts = new AccountRepository(this);
        roster = new RosterRepository(this);
        worlds = new WorldRepository(this);
        preferences = new PreferenceRepository(this);
        DepotSchema.alignDefaults(this);
    }

    /** One operator-facing line describing the live backend for startup logs. */
    public String describe() {
        return storage.describe();
    }

    public void observe(Observer observer) {
        storage.observe(observer);
    }

    public Path file() {
        return storage.file();
    }

    /** Fold the WAL back into the main file after every writer has stopped. */
    public void checkpoint() {
        storage.checkpoint();
    }

    /** Current WAL size; used by the maintenance alarm and shutdown report. */
    public long walBytes() {
        return storage.walBytes();
    }

    /**
     * Periodic maintenance: checkpoint a WAL that has grown past {@code alarmBytes} and
     * report the observed size so the caller can raise an alarm. Never drops writes.
     */
    public long maintain(long alarmBytes) {
        return storage.maintain(alarmBytes);
    }

    /** Consistent single-file backup using SQLite's own snapshot; the target must not exist. */
    public Path backup(Path target) throws IOException {
        return storage.backup(target);
    }

    public <T> T read(StorageEngine.Work<T> work) throws IOException {
        return storage.read(work);
    }

    public <T> T write(StorageEngine.Work<T> work) throws IOException {
        return storage.write(work);
    }

    public <T> T writeBounded(long timeoutMillis, StorageEngine.Work<T> work) throws IOException {
        return storage.writeBounded(timeoutMillis, work);
    }

    /** Reclaim expired inventory on its own transaction instead of on every write.
     *
     * <p>Reads already hide an item whose deadline passed, so this sweep owns only the
     * durable deletion, slot reconciliation and the revision each affected world publishes.
     * The scheduled caller bounds the delay; the world-state pollers still ask for a sweep
     * when a deadline is due so an observed knight notices within a poll interval.</p>
     */
    public void sweepExpired() throws IOException {
        write(connection -> {
            long expiryStart = System.nanoTime();
            try {
                InventoryExpiry.prune(connection, System.currentTimeMillis());
            } finally {
                StorageTelemetry.expiry(System.nanoTime() - expiryStart);
            }
            return null;
        });
    }
    /** Stop accepting work; the engine drains its pools before returning. */
    public void close() {
        storage.close();
    }

    /** Expected business refusal: rollback normally, without reporting a storage failure. */
    public static final class Refused extends IOException {
        public Refused(String message) {
            super(message);
        }
    }

    /** Availability is advisory; the unique index arbitrates competing writes. */
    public boolean knightNameInUse(String name, int accountId, int knightId) throws IOException {
        return roster.knightNameInUse(name, accountId, knightId);
    }

    public AccountIdentity identity(String username) throws IOException {
        return accounts.identity(username);
    }

    public boolean current(int id, long revision) throws IOException {
        return accounts.current(id, revision);
    }
    /** Ordinary account preference rows in the existing integer metadata table; schema stays unchanged. */
    public boolean inspectionHidden(int accountId, long authRevision) throws IOException {
        return preferences.inspectionHidden(accountId, authRevision);
    }

    public void inspectionHidden(int accountId, long authRevision, boolean hidden) throws IOException {
        preferences.inspectionHidden(accountId, authRevision, hidden);
    }

    /** Last acknowledged permanent scene, keyed by the non-recycled world identity. */
    public int lastTownScene(int accountId, int knightId, long authRevision) throws IOException {
        return preferences.lastTownScene(accountId, knightId, authRevision);
    }

    public void lastTownScene(int accountId, int knightId, long authRevision, int scene) throws IOException {
        preferences.lastTownScene(accountId, knightId, authRevision, scene);
    }

    /** When this knight's last session ended, as published on a guild roster. */
    public void lastSession(int worldId, long when) throws IOException {
        if (worldId <= 0) throw new IOException("Invalid knight identity");
        write(c -> {
            try (var s = c.prepareStatement("UPDATE world_characters SET last_session=? WHERE world_id=?")) {
                s.setLong(1, when);
                s.setInt(2, worldId);
                s.executeUpdate();
            }
            return null;
        });
    }
    /** SystemSender.ORIENTATION ("Spiral HQ") in the stock uplink enum. */
    public static final int ORIENTATION_SENDER = 6;
    /** The 2026-11-05 new-player route: knights skip Rescue Camp and arrive in Haven at 2-1. */
    public static final int ARRIVAL_RANK = 2, ARRIVAL_SUBRANK = 1;

    public static final String SKIPPED_CAMP_ATTACHMENT = "Weapon/Bomb/Proto Bomb";
    /** Server-owned Crash Site settlement. Collected heat, receipt, safe return, the 2-1 arrival
     * rank and the stock "skipped rescue camp" orientation letter commit together, once. */
    public WorldProfile completeTutorial(int accountId, int knightId, long authRevision, int worldId, long revision)
            throws IOException {
        return worlds.completeTutorial(accountId, knightId, authRevision, worldId, revision);
    }

    public WorldProfile completeTutorial(
            int accountId,
            int knightId,
            long authRevision,
            int worldId,
            long revision,
            float heat,
            org.tortodrone.core.town.TownCatalog rules)
            throws IOException {
        return worlds.completeTutorial(accountId, knightId, authRevision, worldId, revision, heat, rules);
    }

    public Set<String> knightMemories(int accountId, int knightId, long authRevision) throws IOException {
        return worlds.knightMemories(accountId, knightId, authRevision);
    }

    public org.tortodrone.core.character.KnightMemoryState knightMemories(
            int accountId,
            int knightId,
            long authRevision,
            int worldId,
            long revision,
            List<org.tortodrone.core.character.KnightMemory> operations)
            throws IOException {
        return worlds.knightMemories(accountId, knightId, authRevision, worldId, revision, operations);
    }

    public Map<String, org.tortodrone.core.character.KnightObjective.State> knightObjectives(
            int accountId, int knightId, long authRevision) throws IOException {
        return worlds.knightObjectives(accountId, knightId, authRevision);
    }

    public org.tortodrone.core.character.KnightStory knightStory(
            int accountId,
            int knightId,
            long authRevision,
            int worldId,
            long revision,
            List<org.tortodrone.core.character.KnightMemory> operations,
            List<org.tortodrone.core.character.KnightObjective> objectives)
            throws IOException {
        return worlds.knightStory(accountId, knightId, authRevision, worldId, revision, operations, objectives);
    }

    public List<AccountSummary> list() throws IOException {
        return accounts.list();
    }

    public int create(String username, Passwords.Protection protection, boolean gameMaster) throws IOException {
        return accounts.create(username, protection, gameMaster);
    }

    public void password(String username, Passwords.Protection protection, int expectedId) throws IOException {
        accounts.password(username, protection, expectedId);
    }

    public void gameMaster(String username, boolean gameMaster, int expectedId) throws IOException {
        accounts.gameMaster(username, gameMaster, expectedId);
    }
    /** Toggle atomically with other local tools; no stale read/modify/write window. */
    public boolean toggleGameMaster(String username) throws IOException {
        return accounts.toggleGameMaster(username);
    }

    public void delete(String username, int expectedId) throws IOException {
        accounts.delete(username, expectedId);
    }

    public int nextKnight(int id) throws IOException {
        return accounts.nextKnight(id);
    }

    public List<Knight> roster(int id) throws IOException {
        return roster.roster(id);
    }
    /** One SQLite snapshot for the roster, allocation counter and compare-and-swap revision. */
    public RosterState rosterState(int id) throws IOException {
        return roster.rosterState(id);
    }

    public void deleteKnight(String username, String name, int expectedAccount, int expectedWorld) throws IOException {
        roster.deleteKnight(username, name, expectedAccount, expectedWorld);
    }

    public WorldProfile worldProfile(int accountId, int knightId, long authRevision) throws IOException {
        return worlds.worldProfile(accountId, knightId, authRevision);
    }

    public WorldProfile worldProfile(int accountId, int knightId, long authRevision, WorldProfile cached)
            throws IOException {
        return worlds.worldProfile(accountId, knightId, authRevision, cached);
    }
    /** Lightweight consistent metadata for active world observers; inventories load only on change. */
    public Map<Integer, org.tortodrone.core.character.WorldSummary> worldStates() throws IOException {
        return worlds.worldStates();
    }
    /** Indexed revision probe; does not materialize inventory or town state. */
    public org.tortodrone.core.character.WorldSummary knightState(String username, String knight) throws IOException {
        return worlds.knightState(username, knight);
    }
    /** Current world state without an authentication-revision check, for read-only publications. */
    public WorldProfile profile(int accountId, int knightId) throws IOException {
        return worlds.profile(accountId, knightId);
    }

    private final AdministrationRepository administration = new AdministrationRepository(this);

    public WorldProfile inspectKnight(String username, String knightName) throws IOException {
        return administration.inspectKnight(username, knightName);
    }
    /** Local administration only; target identity, revision and audit share one transaction. */
    public WorldProfile progress(
            String username,
            String knightName,
            int expectedAccount,
            int expectedWorld,
            Integer rank,
            Integer subrank,
            Integer prestige)
            throws IOException {
        return administration.progress(username, knightName, expectedAccount, expectedWorld, rank, subrank, prestige);
    }

    public WorldProfile progress(
            String username,
            String knightName,
            int expectedAccount,
            int expectedWorld,
            Integer rank,
            Integer subrank,
            Integer prestige,
            String starterSprite)
            throws IOException {
        return administration.progress(
                username, knightName, expectedAccount, expectedWorld, rank, subrank, prestige, starterSprite);
    }

    public WorldProfile progress(
            String username,
            String knightName,
            int expectedAccount,
            int expectedWorld,
            Integer rank,
            Integer subrank,
            Integer prestige,
            String starterSprite,
            long expectedRevision)
            throws IOException {
        return administration.progress(
                username,
                knightName,
                expectedAccount,
                expectedWorld,
                rank,
                subrank,
                prestige,
                starterSprite,
                expectedRevision);
    }

    public WorldProfile currency(
            String username,
            String knightName,
            int expectedAccount,
            int expectedWorld,
            org.tortodrone.core.character.Currency currency,
            long delta)
            throws IOException {
        return administration.currency(username, knightName, expectedAccount, expectedWorld, currency, delta);
    }

    public WorldProfile setCurrency(
            String username,
            String knightName,
            int expectedAccount,
            int expectedWorld,
            org.tortodrone.core.character.Currency currency,
            long amount)
            throws IOException {
        return administration.setCurrency(username, knightName, expectedAccount, expectedWorld, currency, amount);
    }

    public WorldProfile administrativeCurrency(
            String username,
            String knightName,
            int expectedAccount,
            int expectedWorld,
            org.tortodrone.core.character.Currency currency,
            long amount,
            boolean absolute,
            long expectedRevision)
            throws IOException {
        return administration.administrativeCurrency(
                username, knightName, expectedAccount, expectedWorld, currency, amount, absolute, expectedRevision);
    }
    /** Local administrator quantity/removal, audited and published by the existing revision poller. */
    public WorldProfile itemQuantity(
            String username,
            String knightName,
            int expectedAccount,
            int expectedWorld,
            long itemId,
            int quantity,
            org.tortodrone.core.character.ItemCatalog catalog)
            throws IOException {
        return administration.itemQuantity(
                username, knightName, expectedAccount, expectedWorld, itemId, quantity, catalog);
    }

    public WorldProfile itemQuantity(
            String username,
            String knightName,
            int expectedAccount,
            int expectedWorld,
            long itemId,
            int quantity,
            org.tortodrone.core.character.ItemCatalog catalog,
            long expectedRevision)
            throws IOException {
        return administration.itemQuantity(
                username, knightName, expectedAccount, expectedWorld, itemId, quantity, catalog, expectedRevision);
    }

    public WorldProfile equip(int accountId, int knightId, long revision, long itemId, Integer slot)
            throws IOException {
        return administration.equip(accountId, knightId, revision, itemId, slot);
    }

    public WorldProfile administrativeEquipment(
            String username,
            String knight,
            int account,
            int world,
            long revision,
            long itemId,
            Integer slot,
            String grant,
            org.tortodrone.core.character.ItemCatalog catalog,
            org.tortodrone.core.town.TownCatalog rules)
            throws IOException {
        return administration.administrativeEquipment(
                username, knight, account, world, revision, itemId, slot, grant, catalog, rules);
    }

    public WorldProfile sprite(
            String username,
            String knight,
            int account,
            int world,
            long revision,
            int spriteId,
            int level,
            java.util.List<Integer> powers,
            java.util.List<Integer> ultimates,
            Integer perk,
            String harness,
            org.tortodrone.core.character.ItemCatalog catalog,
            org.tortodrone.core.town.TownCatalog rules)
            throws IOException {
        return administration.sprite(
                username, knight, account, world, revision, spriteId, level, powers, ultimates, perk, harness, catalog,
                rules);
    }

    public WorldProfile equippedSprite(
            String username,
            String knight,
            int account,
            int world,
            long revision,
            int spriteId,
            org.tortodrone.core.character.ItemCatalog catalog,
            org.tortodrone.core.town.TownCatalog rules)
            throws IOException {
        return administration.equippedSprite(username, knight, account, world, revision, spriteId, catalog, rules);
    }

    public WorldProfile createSprite(
            String username,
            String knight,
            int account,
            int world,
            long revision,
            String config,
            org.tortodrone.core.character.ItemCatalog catalog,
            org.tortodrone.core.town.TownCatalog rules)
            throws IOException {
        return administration.createSprite(username, knight, account, world, revision, config, catalog, rules);
    }
    /** Permission and target identity are checked under the same write lock as allocation. */
    public WorldProfile grantItems(
            String username,
            String knightName,
            int expectedAccount,
            int expectedWorld,
            org.tortodrone.core.character.ItemCatalog.Entry entry,
            int quantity,
            int actorAccount,
            long actorRevision)
            throws IOException {
        return administration.grantItems(
                username, knightName, expectedAccount, expectedWorld, entry, quantity, actorAccount, actorRevision);
    }

    public WorldProfile grantItems(
            String username,
            String knightName,
            int expectedAccount,
            int expectedWorld,
            org.tortodrone.core.character.ItemCatalog.Entry entry,
            int quantity,
            int actorAccount,
            long actorRevision,
            org.tortodrone.character.ItemModifiers modifiers,
            org.tortodrone.core.town.TownCatalog rules)
            throws IOException {
        return administration.grantItems(
                username,
                knightName,
                expectedAccount,
                expectedWorld,
                entry,
                quantity,
                actorAccount,
                actorRevision,
                modifiers,
                rules);
    }

    public WorldProfile grantItems(
            String username,
            String knightName,
            int expectedAccount,
            int expectedWorld,
            org.tortodrone.core.character.ItemCatalog.Entry entry,
            int quantity,
            int actorAccount,
            long actorRevision,
            org.tortodrone.character.ItemModifiers modifiers,
            org.tortodrone.core.town.TownCatalog rules,
            boolean locked,
            int expireDays)
            throws IOException {
        return administration.grantItems(
                username,
                knightName,
                expectedAccount,
                expectedWorld,
                entry,
                quantity,
                actorAccount,
                actorRevision,
                modifiers,
                rules,
                locked,
                expireDays);
    }
    /** Local administration only; a stale inspector cannot overwrite newly forged or traded gear. */
    public WorldProfile itemModifiers(
            String username,
            String knightName,
            int expectedAccount,
            int expectedWorld,
            long expectedRevision,
            long itemId,
            org.tortodrone.character.ItemModifiers modifiers,
            org.tortodrone.core.character.ItemCatalog catalog,
            org.tortodrone.core.town.TownCatalog rules)
            throws IOException {
        return administration.itemModifiers(
                username,
                knightName,
                expectedAccount,
                expectedWorld,
                expectedRevision,
                itemId,
                modifiers,
                catalog,
                rules);
    }
    /** Web/local administration; expected identity and revision are checked inside BEGIN IMMEDIATE. */
    public WorldProfile itemAccessory(
            String username,
            String knightName,
            int expectedAccount,
            int expectedWorld,
            long expectedRevision,
            long itemId,
            String accessory,
            org.tortodrone.core.town.TownCatalog rules)
            throws IOException {
        return administration.itemAccessory(
                username, knightName, expectedAccount, expectedWorld, expectedRevision, itemId, accessory, rules);
    }

    public List<WorldProfile> trade(
            WorldProfile first,
            long firstAuth,
            Map<Long, Integer> firstItems,
            int firstCrowns,
            int firstEnergy,
            WorldProfile second,
            long secondAuth,
            Map<Long, Integer> secondItems,
            int secondCrowns,
            int secondEnergy)
            throws IOException {
        return administration.trade(
                first,
                firstAuth,
                firstItems,
                firstCrowns,
                firstEnergy,
                second,
                secondAuth,
                secondItems,
                secondCrowns,
                secondEnergy);
    }

    public List<WorldProfile> trade(
            WorldProfile first,
            long firstAuth,
            Map<Long, Integer> firstItems,
            int firstCrowns,
            int firstEnergy,
            WorldProfile second,
            long secondAuth,
            Map<Long, Integer> secondItems,
            int secondCrowns,
            int secondEnergy,
            org.tortodrone.core.character.ItemCatalog catalog)
            throws IOException {
        return administration.trade(
                first,
                firstAuth,
                firstItems,
                firstCrowns,
                firstEnergy,
                second,
                secondAuth,
                secondItems,
                secondCrowns,
                secondEnergy,
                catalog);
    }

    public void saveRoster(int id, List<Knight> knights, int next, long revision, long rosterRevision)
            throws IOException {
        roster.saveRoster(id, knights, next, revision, rosterRevision);
    }

    public void saveRoster(
            int id, List<Knight> knights, int next, long revision, long rosterRevision, int openingKnight)
            throws IOException {
        roster.saveRoster(id, knights, next, revision, rosterRevision, openingKnight);
    }
}
