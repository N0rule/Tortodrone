package org.tortodrone.account;

import java.io.IOException;
import java.net.Socket;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import org.tortodrone.character.*;
import org.tortodrone.character.CharacterStore;
import org.tortodrone.core.character.Currency;
import org.tortodrone.core.character.ItemCatalog;
import org.tortodrone.core.character.Knight;
import org.tortodrone.core.character.WorldProfile;
import org.tortodrone.storage.Database;

/** Shared account service for the game server and local administration application. */
public final class AccountStore implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(AccountStore.class.getName());
    public static final String DEFAULT_USERNAME = "tortodrone";

    public record Account(int id, String username, boolean gameMaster, long authRevision, CharacterStore characters) {}

    public enum LoginFailure {
        NO_SUCH_USER,
        INVALID_PASSWORD
    }

    public record LoginResult(Account account, LoginFailure failure) {}

    public record Summary(int id, String username, boolean gameMaster, int knights, long createdAt) {}

    private record Stored(
            int id,
            String username,
            Passwords.Protection password,
            boolean gameMaster,
            long revision,
            CharacterStore characters) {}

    private final Database database;
    private boolean closed;
    private final ItemCatalog catalog;
    private final org.tortodrone.core.town.TownCatalog town;
    private final Map<String, Stored> memory = new TreeMap<>();
    private final Map<Integer, CharacterStore> rosters = new ConcurrentHashMap<>();
    private final AccountAttachments attachments = new AccountAttachments();
    private final AccountAttachments.Host attachmentHost = new AccountAttachments.Host() {
        @Override
        public boolean current(Account account) throws IOException {
            return AccountStore.this.current(account);
        }

        @Override
        public boolean gameMaster(Account account) throws IOException {
            synchronized (AccountStore.this) {
                if (database != null) {
                    var identity = database.identity(account.username());
                    if (identity == null
                            || identity.id() != account.id()
                            || identity.authRevision() != account.authRevision())
                        throw new IOException("Account changed; reconnect");
                    return identity.gameMaster();
                }
                var stored = require(account.username(), account.id());
                if (stored.revision() != account.authRevision()) throw new IOException("Account changed; reconnect");
                return stored.gameMaster();
            }
        }
    };
    private ScheduledExecutorService maintenance;
    private int nextId = 1;

    /** Isolated wire tests retain their explicit synthetic account, never a production backdoor. */
    public AccountStore(CharacterStore characters) throws IOException {
        database = null;
        catalog = characters.catalog();
        town = org.tortodrone.core.town.TownCatalog.empty();
        nextId = characters.accountId() + 1;
        char[] password = DEFAULT_USERNAME.toCharArray();
        try {
            memory.put(
                    canonical(characters.username()),
                    new Stored(
                            characters.accountId(),
                            characters.username(),
                            Passwords.protect(password),
                            false,
                            1,
                            characters));
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    public AccountStore(Path directory) throws IOException {
        this(directory, false);
    }

    public AccountStore(Path directory, boolean deploymentLocked) throws IOException {
        this(
                directory,
                deploymentLocked,
                org.tortodrone.resources.ContentManager.load(
                        directory.toAbsolutePath().normalize().getParent()));
    }

    private AccountStore(Path directory, boolean deploymentLocked, org.tortodrone.resources.ContentRegistry content)
            throws IOException {
        this(directory, deploymentLocked, content.items(), content.town());
    }

    public AccountStore(Path directory, boolean deploymentLocked, ItemCatalog catalog) throws IOException {
        this(directory, deploymentLocked, catalog, org.tortodrone.core.town.TownCatalog.empty());
    }

    public AccountStore(
            Path directory, boolean deploymentLocked, ItemCatalog catalog, org.tortodrone.core.town.TownCatalog town)
            throws IOException {
        this.catalog = Objects.requireNonNull(catalog);
        this.town = Objects.requireNonNull(town);
        database = new Database(directory, deploymentLocked);
    }

    public ItemCatalog catalog() {
        return catalog;
    }

    public org.tortodrone.core.town.TownCatalog townRules() {
        return town;
    }

    public org.tortodrone.storage.DepotStore depot() throws IOException {
        if (database == null) throw new IOException("Supply Depot requires SQLite storage");
        return new org.tortodrone.storage.DepotStore(database, catalog, town);
    }

    /** Guild reads for the local console. Guild mutations stay with the game service. */
    public org.tortodrone.storage.GuildStore guilds() throws IOException {
        if (database == null) throw new IOException("Guilds require SQLite storage");
        return new org.tortodrone.storage.GuildStore(database);
    }
    /** Local admin access; no game invocation dispatch exposes these methods. */
    public org.tortodrone.storage.AuctionHouse auctions() throws IOException {
        if (database == null) throw new IOException("Auctions require SQLite storage");
        return new org.tortodrone.storage.AuctionHouse(database, catalog, org.tortodrone.core.town.TownCatalog.empty());
    }

    /** Shares the attachment lock with login, so no live session can race the write. A live
     *  Knight picks the forced change up on its next world poll; the Arsenal Station rule is a
     *  client-side gate, not a storage one. */
    public WorldProfile administrativeEquipment(
            String username,
            String knight,
            int account,
            int world,
            long revision,
            long itemId,
            Integer slot,
            String grant)
            throws IOException {
        validateUsername(username);
        if (database == null || revision < 0 || account <= 0 || world <= 0)
            throw new IOException("A current knight revision is required");
        synchronized (attachments.lock(account)) {
            return database.administrativeEquipment(
                    username, knight, account, world, revision, itemId, slot, grant, catalog, town);
        }
    }
    /** Domain view of one stored knight row for a read-only publication. */
    public org.tortodrone.core.character.WorldSummary knightState(String username, String knight) throws IOException {
        validateUsername(username);
        if (database == null) throw new IOException("Knight inspection requires SQLite storage");
        return database.knightState(username, knight);
    }
    /** Process-wide storage counters for the admin status view; observation only. */
    public Database.StorageMetrics storageMetrics() throws IOException {
        if (database == null) throw new IOException("Storage metrics require SQLite storage");
        return database.storageMetrics();
    }
    /** Reclaim expired inventory; the scheduled owner runs outside every session monitor. */
    public void sweepExpiredItems() throws IOException {
        if (database != null) database.sweepExpired();
    }

    public WorldProfile progress(
            String username,
            String knight,
            Integer rank,
            Integer subrank,
            Integer prestige,
            int expectedAccount,
            int expectedWorld)
            throws IOException {
        return progress(username, knight, rank, subrank, prestige, expectedAccount, expectedWorld, null);
    }

    public WorldProfile progress(
            String username,
            String knight,
            Integer rank,
            Integer subrank,
            Integer prestige,
            int expectedAccount,
            int expectedWorld,
            String starterSprite)
            throws IOException {
        if (username != null) validateUsername(username);
        if (database == null) throw new IOException("Knight progress requires SQLite storage");
        return database.progress(
                username, knight, expectedAccount, expectedWorld, rank, subrank, prestige, starterSprite);
    }

    public WorldProfile progress(
            String username,
            String knight,
            Integer rank,
            Integer subrank,
            Integer prestige,
            int expectedAccount,
            int expectedWorld,
            String sprite,
            long expectedRevision)
            throws IOException {
        validateUsername(username);
        if (database == null || expectedRevision < 0) throw new IOException("A current knight revision is required");
        return database.progress(
                username, knight, expectedAccount, expectedWorld, rank, subrank, prestige, sprite, expectedRevision);
    }

    public WorldProfile administrativeCurrency(
            String username,
            String knight,
            Currency currency,
            long amount,
            boolean absolute,
            int expectedAccount,
            int expectedWorld,
            long expectedRevision)
            throws IOException {
        validateUsername(username);
        if (database == null || expectedRevision < 0) throw new IOException("A current knight revision is required");
        return database.administrativeCurrency(
                username, knight, expectedAccount, expectedWorld, currency, amount, absolute, expectedRevision);
    }

    public WorldProfile grantItems(
            String username, String knight, String config, int quantity, int expectedAccount, int expectedWorld)
            throws IOException {
        if (username != null) validateUsername(username);
        if (database == null) throw new IOException("Item grants require SQLite storage");
        return database.grantItems(
                username, knight, expectedAccount, expectedWorld, catalog.require(config), quantity, -1, -1);
    }

    public WorldProfile grantItems(
            String username,
            String knight,
            String config,
            int quantity,
            int expectedAccount,
            int expectedWorld,
            org.tortodrone.character.ItemModifiers modifiers)
            throws IOException {
        validateUsername(username);
        if (database == null) throw new IOException("Item grants require SQLite storage");
        return database.grantItems(
                username,
                knight,
                expectedAccount,
                expectedWorld,
                catalog.require(config),
                quantity,
                -1,
                -1,
                modifiers,
                town);
    }

    public WorldProfile grantItems(
            String username,
            String knight,
            String config,
            int quantity,
            int expectedAccount,
            int expectedWorld,
            org.tortodrone.character.ItemModifiers modifiers,
            boolean bound,
            int expireDays)
            throws IOException {
        validateUsername(username);
        if (database == null) throw new IOException("Item grants require SQLite storage");
        return database.grantItems(
                username,
                knight,
                expectedAccount,
                expectedWorld,
                catalog.require(config),
                quantity,
                -1,
                -1,
                modifiers,
                town,
                bound,
                expireDays);
    }

    public WorldProfile itemAccessory(
            String username,
            String knight,
            long item,
            String accessory,
            int expectedAccount,
            int expectedWorld,
            long expectedRevision)
            throws IOException {
        validateUsername(username);
        if (database == null) throw new IOException("Item editing requires SQLite storage");
        return database.itemAccessory(
                username, knight, expectedAccount, expectedWorld, expectedRevision, item, accessory, town);
    }

    public WorldProfile itemModifiers(
            String username,
            String knight,
            long itemId,
            org.tortodrone.character.ItemModifiers modifiers,
            int expectedAccount,
            int expectedWorld,
            long expectedRevision)
            throws IOException {
        validateUsername(username);
        if (database == null) throw new IOException("Item editing requires SQLite storage");
        return database.itemModifiers(
                username, knight, expectedAccount, expectedWorld, expectedRevision, itemId, modifiers, catalog, town);
    }

    /** Console administration of an owned Battle Sprite: level, ranks, ultimate, perk, harness. */
    public WorldProfile sprite(
            String username,
            String knight,
            int spriteId,
            int level,
            java.util.List<Integer> powers,
            java.util.List<Integer> ultimates,
            Integer perk,
            String harness,
            int expectedAccount,
            int expectedWorld,
            long expectedRevision)
            throws IOException {
        validateUsername(username);
        if (database == null) throw new IOException("Sprite editing requires SQLite storage");
        return database.sprite(
                username,
                knight,
                expectedAccount,
                expectedWorld,
                expectedRevision,
                spriteId,
                level,
                powers,
                ultimates,
                perk,
                harness,
                catalog,
                town);
    }

    /** Console administration: the sprite this knight equips and shows on both surfaces. */
    public WorldProfile equippedSprite(
            String username, String knight, int spriteId, int expectedAccount, int expectedWorld, long expectedRevision)
            throws IOException {
        validateUsername(username);
        if (database == null) throw new IOException("Sprite editing requires SQLite storage");
        return database.equippedSprite(
                username, knight, expectedAccount, expectedWorld, expectedRevision, spriteId, catalog, town);
    }

    /** Console administration: add a catalog Battle Sprite the knight does not own yet. */
    public WorldProfile createSprite(
            String username,
            String knight,
            String config,
            int expectedAccount,
            int expectedWorld,
            long expectedRevision)
            throws IOException {
        validateUsername(username);
        if (database == null) throw new IOException("Sprite editing requires SQLite storage");
        return database.createSprite(
                username, knight, expectedAccount, expectedWorld, expectedRevision, config, catalog, town);
    }

    public void observeDatabase(Database.Observer observer) {
        if (database != null) database.observe(observer);
    }

    public Path databaseFile() {
        return database == null ? null : database.file();
    }
    /** Consistent snapshot written while the server keeps running; storage owns the mechanism. */
    public Path backup(Path target) throws IOException {
        if (database == null) throw new IOException("Backups require SQLite storage");
        return database.backup(target);
    }
    /**
     * Periodic WAL maintenance. A checkpoint runs only after the WAL crosses the alarm size,
     * and the observed size is reported so the caller can warn without blocking writes.
     */
    public synchronized void watchStorage(long alarmBytes, java.util.function.LongConsumer alarm) {
        watchStorage(alarmBytes, alarm, message -> LOG.log(System.Logger.Level.WARNING, message));
    }
    /** @param warning receives maintenance failures, so the server can route them to its own log */
    public synchronized void watchStorage(
            long alarmBytes, java.util.function.LongConsumer alarm, java.util.function.Consumer<String> warning) {
        if (database == null || maintenance != null) return;
        maintenance = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "StorageMaintenance");
            thread.setDaemon(true);
            return thread;
        });
        maintenance.scheduleWithFixedDelay(
                () -> {
                    try {
                        long wal = database.maintain(alarmBytes);
                        if (wal >= alarmBytes) alarm.accept(wal);
                    } catch (RuntimeException failure) {
                        warning.accept("Storage maintenance failed; WAL growth is unmanaged: " + failure);
                    }
                },
                60,
                60,
                TimeUnit.SECONDS);
    }

    public synchronized List<Summary> list() throws IOException {
        if (database != null)
            return database.list().stream()
                    .map(a -> new Summary(a.id(), a.username(), a.gameMaster(), a.knights(), a.createdAt()))
                    .toList();
        return memory.values().stream()
                .map(a -> new Summary(
                        a.id(),
                        a.username(),
                        a.gameMaster(),
                        a.characters().roster().size(),
                        0))
                .sorted(Comparator.comparingInt(Summary::id))
                .toList();
    }
    /** Read-only local administration, without authenticating or changing session privileges. */
    public synchronized List<Knight> knights(String username) throws IOException {
        return charactersForAdministration(username).roster();
    }

    public synchronized WorldProfile worldProfile(String username, String knight) throws IOException {
        try {
            return charactersForAdministration(username).worldProfile(knight, -1);
        } catch (CharacterStore.Refused refused) {
            throw new IOException(refused.getMessage());
        }
    }

    public void deleteKnight(String username, String knight, int expectedAccount, int expectedWorld)
            throws IOException {
        validateUsername(username);
        if (database == null) throw new IOException("Local knight deletion requires SQLite storage");
        synchronized (attachments.lock(expectedAccount)) {
            // Verify ownership and target knight before disconnecting any active session.
            var identity = database.identity(username);
            if (identity == null || identity.id() != expectedAccount)
                throw new IOException("Account changed; refresh the account list");
            var profile = worldProfile(username, knight);
            if (profile.accountId() != expectedAccount || profile.worldId() != expectedWorld)
                throw new IOException("Knight changed; refresh the knight list");
            attachments.disconnect(expectedAccount);
            database.deleteKnight(username, knight, expectedAccount, expectedWorld);
            var roster = rosters.get(expectedAccount);
            if (roster != null) roster.refresh();
        }
    }

    private CharacterStore charactersForAdministration(String username) throws IOException {
        validateUsername(username);
        if (database == null) return require(username, -1).characters();
        var identity = database.identity(username);
        if (identity == null) throw new IOException("No such account");
        return new CharacterStore(database, identity.id(), identity.username(), catalog);
    }

    public synchronized WorldProfile currency(
            String username, String knight, Currency currency, long delta, int expectedAccount, int expectedWorld)
            throws IOException {
        if (username != null) validateUsername(username);
        if (database == null) throw new IOException("Currency requires SQLite storage");
        return database.currency(username, knight, expectedAccount, expectedWorld, currency, delta);
    }

    public WorldProfile setCurrency(
            String username, String knight, Currency currency, long amount, int expectedAccount, int expectedWorld)
            throws IOException {
        if (username != null) validateUsername(username);
        if (database == null) throw new IOException("Currency requires SQLite storage");
        return database.setCurrency(username, knight, expectedAccount, expectedWorld, currency, amount);
    }

    public WorldProfile inspectKnight(String name) throws IOException {
        if (database == null) throw new IOException("Inspection requires SQLite storage");
        return database.inspectKnight(null, name);
    }

    public WorldProfile itemQuantity(
            String username, String knight, long item, int quantity, int expectedAccount, int expectedWorld)
            throws IOException {
        validateUsername(username);
        if (database == null) throw new IOException("Inventory administration requires SQLite storage");
        return database.itemQuantity(username, knight, expectedAccount, expectedWorld, item, quantity, catalog);
    }

    public WorldProfile itemQuantity(
            String username,
            String knight,
            long item,
            int quantity,
            int expectedAccount,
            int expectedWorld,
            long expectedRevision)
            throws IOException {
        validateUsername(username);
        if (database == null || expectedRevision < 0) throw new IOException("A current inventory revision is required");
        return database.itemQuantity(
                username, knight, expectedAccount, expectedWorld, item, quantity, catalog, expectedRevision);
    }

    public void create(String username, char[] password) throws IOException {
        create(username, password, false);
    }

    public synchronized void create(String username, char[] password, boolean gameMaster) throws IOException {
        validateUsername(username);
        Passwords.Protection protection = Passwords.protect(password);
        if (database != null) {
            database.create(username, protection, gameMaster);
            return;
        }
        if (memory.containsKey(canonical(username))) throw new IOException("Account already exists");
        if (memory.size() >= 1000 || nextId == Integer.MAX_VALUE) throw new IOException("Account limit reached");
        memory.put(
                canonical(username),
                new Stored(nextId, username, protection, gameMaster, 1, new CharacterStore(nextId, username)));
        nextId++;
    }

    public void setPassword(String username, char[] password) throws IOException {
        setPassword(username, password, -1);
    }

    public synchronized void setPassword(String username, char[] password, int expectedId) throws IOException {
        Passwords.Protection protection = Passwords.protect(password);
        if (database != null) {
            database.password(username, protection, expectedId);
            return;
        }
        Stored old = require(username, expectedId);
        memory.put(
                canonical(username),
                new Stored(
                        old.id(), old.username(), protection, old.gameMaster(), old.revision() + 1, old.characters()));
    }

    public void setGameMaster(String username, boolean gameMaster) throws IOException {
        setGameMaster(username, gameMaster, -1);
    }

    public synchronized void setGameMaster(String username, boolean gameMaster, int expectedId) throws IOException {
        if (database != null) {
            database.gameMaster(username, gameMaster, expectedId);
            return;
        }
        Stored old = require(username, expectedId);
        memory.put(
                canonical(username),
                new Stored(old.id(), old.username(), old.password(), gameMaster, old.revision(), old.characters()));
    }

    public synchronized boolean toggleGameMaster(String username) throws IOException {
        validateUsername(username);
        if (database != null) return database.toggleGameMaster(username);
        Stored old = require(username, -1);
        boolean enabled = !old.gameMaster();
        setGameMaster(username, enabled, old.id());
        return enabled;
    }

    public void delete(String username) throws IOException {
        delete(username, -1);
    }

    public synchronized void delete(String username, int expectedId) throws IOException {
        if (database != null) {
            database.delete(username, expectedId);
            return;
        }
        require(username, expectedId);
        memory.remove(canonical(username));
    }

    public synchronized boolean isGameMaster(int id) throws IOException {
        return list().stream().anyMatch(a -> a.id() == id && a.gameMaster());
    }

    public boolean checkPassword(String username, char[] password) throws IOException {
        char[] hash = Passwords.transform(password);
        try {
            return authenticate(username, hash) != null;
        } finally {
            Arrays.fill(hash, '\0');
        }
    }

    public Account authenticate(String username, char[] hash) throws IOException {
        return login(username, hash).account();
    }
    /** Resolve the error from the same identity snapshot used to verify the password. */
    public LoginResult login(String username, char[] hash) throws IOException {
        if (username == null) return new LoginResult(null, LoginFailure.NO_SUCH_USER);
        if (database != null) {
            var identity = database.identity(username);
            byte[] salt = identity == null ? new byte[16] : identity.salt(),
                    verifier = identity == null ? new byte[32] : identity.verifier();
            boolean matches = Passwords.matches(hash, salt, verifier);
            if (identity == null) return new LoginResult(null, LoginFailure.NO_SUCH_USER);
            if (!matches || !database.current(identity.id(), identity.authRevision()))
                return new LoginResult(null, LoginFailure.INVALID_PASSWORD);
            CharacterStore characters = rosters.get(identity.id());
            if (characters == null) {
                characters = new CharacterStore(database, identity.id(), identity.username(), catalog);
                CharacterStore previous = rosters.putIfAbsent(identity.id(), characters);
                if (previous != null) characters = previous;
            }
            characters.refresh();
            return new LoginResult(
                    new Account(
                            identity.id(),
                            identity.username(),
                            identity.gameMaster(),
                            identity.authRevision(),
                            characters),
                    null);
        }
        synchronized (this) {
            Stored stored = memory.get(canonical(username));
            boolean matches = Passwords.matches(
                    hash,
                    stored == null ? new byte[16] : stored.password().salt(),
                    stored == null ? new byte[32] : stored.password().verifier());
            return stored == null
                    ? new LoginResult(null, LoginFailure.NO_SUCH_USER)
                    : matches
                            ? new LoginResult(
                                    new Account(
                                            stored.id(),
                                            stored.username(),
                                            stored.gameMaster(),
                                            stored.revision(),
                                            stored.characters()),
                                    null)
                            : new LoginResult(null, LoginFailure.INVALID_PASSWORD);
        }
    }

    public synchronized boolean current(Account account) throws IOException {
        if (database != null) return database.current(account.id(), account.authRevision());
        Stored stored = memory.get(canonical(account.username()));
        return stored != null && stored.id() == account.id() && stored.revision() == account.authRevision();
    }

    /** Refresh an already-authenticated account snapshot (e.g. after own password change or knight delete). */
    public synchronized Account account(String username, int expectedId) throws IOException {
        if (username == null) return null;
        if (database != null) {
            var identity = database.identity(username);
            if (identity == null || (expectedId >= 0 && identity.id() != expectedId)) return null;
            CharacterStore characters = rosters.get(identity.id());
            if (characters == null) {
                characters = new CharacterStore(database, identity.id(), identity.username(), catalog);
                CharacterStore previous = rosters.putIfAbsent(identity.id(), characters);
                if (previous != null) characters = previous;
            }
            return new Account(
                    identity.id(), identity.username(), identity.gameMaster(), identity.authRevision(), characters);
        }
        Stored stored = memory.get(canonical(username));
        if (stored == null || (expectedId >= 0 && stored.id() != expectedId)) return null;
        return new Account(stored.id(), stored.username(), stored.gameMaster(), stored.revision(), stored.characters());
    }

    @FunctionalInterface
    public interface Session extends AutoCloseable {
        @Override
        void close();

        default boolean current() {
            return true;
        }

        default boolean gameMaster() throws IOException {
            return false;
        }

        default void onInvalidated(Runnable cleanup) {}
    }

    public Session attach(Account account, Socket socket) throws IOException {
        return attachments.attach(account, socket, attachmentHost);
    }
    /** The server owns this watcher; administration never opens a networking endpoint of its own. */
    public synchronized void watchSessions() {
        attachments.watch(attachmentHost);
    }

    @Override
    public void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
            if (maintenance != null) maintenance.shutdownNow();
        }
        attachments.shutdownWatcher();
        attachments.closeSessions();
        if (database != null) {
            database.checkpoint();
            database.close();
        }
    }

    public static char[] transform(char[] password) throws IOException {
        return Passwords.transform(password);
    }

    private Stored require(String username, int expectedId) throws IOException {
        Stored stored = memory.get(canonical(username));
        if (stored == null) throw new IOException("No such account");
        if (expectedId >= 0 && stored.id() != expectedId)
            throw new IOException("Account changed; refresh the account list");
        return stored;
    }

    private static String canonical(String username) {
        return username.toLowerCase(Locale.ROOT);
    }

    public static void validateUsername(String username) throws IOException {
        if (username == null || !username.matches("[A-Za-z][A-Za-z0-9_-]{2,31}"))
            throw new IOException(
                    "Usernames need 3–32 ASCII characters: start with a letter, then letters, digits, underscores or hyphens");
    }
}
