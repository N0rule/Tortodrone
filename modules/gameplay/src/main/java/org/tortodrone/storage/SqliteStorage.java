package org.tortodrone.storage;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** The local SQLite file engine: WAL settings, the dedicated writer, snapshot backup. */
final class SqliteStorage implements StorageEngine {
    private final Path file;
    private volatile boolean closed;
    private final ThreadLocal<Boolean> storageThread = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private ThreadPoolExecutor writer;
    private ExecutorService readers;
    private volatile Observer observer = (operation, millis, failed) -> {};

    /** Queue-wait ceiling for a write issued while a scene or party monitor is held. */
    static final long LOCKED_WRITE_TIMEOUT_MILLIS = 1_000;

    SqliteStorage(Path directory, boolean deploymentLocked) throws IOException {
        file = directory.toAbsolutePath().normalize().resolve("tortodrone.db");
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new IOException("Missing bundled SQLite driver", e);
        }
        Files.createDirectories(file.getParent());
        if (Files.exists(file)) openExisting(directory, deploymentLocked);
        else if (deploymentLocked) initialize();
        else initializeUnderLock(directory);
    }

    void observe(Observer value) {
        observer = Objects.requireNonNull(value);
    }

    @Override
    public String describe() {
        return "SQLite WAL " + file;
    }

    /**
     * Open the 0.42.0 baseline. A database without the project marker is a pre-0.42.0 or
     * unknown file and is refused untouched; the marker is never written by a read.
     */
    private void openExisting(Path directory, boolean deploymentLocked) throws IOException {
        int marker = applicationId();
        if (marker != SchemaMigrations.APPLICATION_ID) {
            throw new IOException(
                    (marker == 0
                            ? "This database predates Tortodrone 0.42.0 and has no project marker; saved data was not changed. Use the last 0.41.x build if it must be exported."
                            : "Unsupported database application_id " + marker + "; saved data was not changed"));
        }
        int version = version();
        if (version < SchemaMigrations.BASELINE || version > SchemaMigrations.LATEST)
            throw new IOException("Unsupported database schema " + version + "; expected " + SchemaMigrations.LATEST
                    + ". Saved data was not changed");
        if (version == SchemaMigrations.LATEST) return;
        if (deploymentLocked) migrate(version);
        else migrateUnderLock(directory, version);
    }

    private void initializeUnderLock(Path directory) throws IOException {
        try (var channel = FileChannel.open(
                        directory.resolve("server.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                var lock = channel.tryLock()) {
            if (lock == null) throw new IOException("Stop the server before initializing the database");
            if (Files.exists(file)) openExisting(directory, false);
            else initialize();
        } catch (OverlappingFileLockException e) {
            throw new IOException("Database initialization is already in progress", e);
        }
    }

    private void migrateUnderLock(Path directory, int from) throws IOException {
        try (var channel = FileChannel.open(
                        directory.resolve("server.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                var lock = channel.tryLock()) {
            if (lock == null) throw new IOException("Stop the server before upgrading the database");
            int current = version();
            if (current == SchemaMigrations.LATEST) return;
            if (current != from) throw new IOException("Database schema changed during upgrade");
            migrate(from);
        } catch (OverlappingFileLockException e) {
            throw new IOException("Stop the server before upgrading the database", e);
        }
    }

    /** Back up the baseline, then run the ordered steps under one transaction. */
    private void migrate(int from) throws IOException {
        Path backups = file.getParent().resolve("backups");
        Files.createDirectories(backups);
        backup(backups.resolve("tortodrone-pre-" + from + "-to-" + SchemaMigrations.LATEST + "-"
                + System.currentTimeMillis() + ".db"));
        try (Connection connection = connect();
                Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys=OFF");
            statement.execute("BEGIN IMMEDIATE");
            try {
                int locked;
                try (var r = statement.executeQuery("PRAGMA user_version")) {
                    r.next();
                    locked = r.getInt(1);
                }
                if (locked != from) throw new IOException("Database schema changed during upgrade");
                SchemaMigrations.apply(connection, from);
                try (var check = statement.executeQuery("PRAGMA foreign_key_check")) {
                    if (check.next()) throw new IOException("Database upgrade failed foreign key validation");
                }
                statement.execute("PRAGMA user_version=" + SchemaMigrations.LATEST);
                statement.execute("COMMIT");
            } catch (SQLException | IOException | RuntimeException failure) {
                try {
                    statement.execute("ROLLBACK");
                } catch (SQLException rollback) {
                    failure.addSuppressed(rollback);
                }
                throw failure;
            } finally {
                try {
                    statement.execute("PRAGMA foreign_keys=ON");
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException error) {
            throw StorageErrors.failure(error);
        }
    }

    Path file() {
        return file;
    }

    /** Fold the WAL back into the main file after every writer has stopped. */
    void checkpoint() {
        checkpoint(true);
    }

    private void checkpoint(boolean truncate) {
        long start = System.nanoTime();
        try (Connection connection = connect();
                var statement = connection.createStatement()) {
            statement.execute("PRAGMA wal_checkpoint(" + (truncate ? "TRUNCATE" : "PASSIVE") + ")");
        } catch (SQLException ignored) {
            // Shutdown must not fail because the file was already closed or removed.
        } finally {
            StorageTelemetry.checkpoint(System.nanoTime() - start);
        }
    }

    /** Current WAL size; used by the maintenance alarm and shutdown report. */
    long walBytes() {
        Path wal = Path.of(file + "-wal");
        try {
            return Files.isRegularFile(wal) ? Files.size(wal) : 0;
        } catch (IOException ignored) {
            return 0;
        }
    }

    /**
     * Periodic maintenance: checkpoint a WAL that has grown past {@code alarmBytes} and
     * report the observed size so the caller can raise an alarm. Never drops writes.
     */
    long maintain(long alarmBytes) {
        long before = walBytes();
        if (before >= alarmBytes) checkpoint(false);
        return before;
    }

    /** Consistent single-file backup using SQLite's own snapshot; the target must not exist. */
    Path backup(Path target) throws IOException {
        Path normalized = target.toAbsolutePath().normalize();
        Files.createDirectories(normalized.getParent());
        if (Files.exists(normalized)) throw new IOException("Backup target already exists: " + normalized);
        read(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("VACUUM INTO ?")) {
                statement.setString(1, normalized.toString());
                statement.execute();
            }
            return null;
        });
        return normalized;
    }

    private Connection connect() throws SQLException {
        if (!Files.isRegularFile(file)) throw new SQLException("Database file is missing or not a regular file");
        Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file);
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys=ON");
            statement.execute("PRAGMA busy_timeout=5000");
            statement.execute("PRAGMA synchronous=NORMAL");
            statement.execute("PRAGMA wal_autocheckpoint=1000");
            statement.execute("PRAGMA journal_size_limit=67108864");
            statement.execute("PRAGMA cache_size=-32768");
        } catch (SQLException e) {
            connection.close();
            throw e;
        }
        return connection;
    }

    /** One platform writer thread; SQLite never runs JDBC on a session virtual thread. */
    private synchronized ThreadPoolExecutor writer() {
        if (writer == null)
            writer = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(), runnable -> {
                Thread thread = new Thread(runnable, "StorageWriter");
                thread.setDaemon(true);
                return thread;
            });
        return writer;
    }

    /** A small platform reader pool; reads never share the writer thread. */
    private synchronized ExecutorService readers() {
        if (readers == null)
            readers = Executors.newFixedThreadPool(4, runnable -> {
                Thread thread = new Thread(runnable, "StorageReader");
                thread.setDaemon(true);
                return thread;
            });
        return readers;
    }

    @Override
    public <T> T read(Work<T> work) throws IOException {
        if (closed) throw new IOException("Storage is closed");
        return submit(readers(), "read", work);
    }

    @Override
    public <T> T write(Work<T> work) throws IOException {
        if (closed) throw new IOException("Storage is closed");
        return submit(writer(), "write", work);
    }

    /**
     * Write with a bounded wait for the dedicated writer to start it.
     *
     * <p>Used only by transactions that run while a scene/party monitor is held. If the writer
     * is still busy when the budget expires, the queued task is removed and refused before it
     * opens a connection, so no payment can commit without the caller seeing it. Once the task
     * has started it is never abandoned: the caller waits for the real outcome, preserving
     * commit-before-publish.
     */
    @Override
    public <T> T writeBounded(long timeoutMillis, Work<T> work) throws IOException {
        if (closed) throw new IOException("Storage is closed");
        if (storageThread.get()) return writeDirect(work);
        if (timeoutMillis <= 0) throw new IOException("Storage busy; try again");
        ThreadPoolExecutor pool = writer();
        var task = new FutureTask<T>(() -> {
            storageThread.set(Boolean.TRUE);
            try {
                return writeDirect(work);
            } finally {
                storageThread.remove();
            }
        });
        pool.execute(task);
        try {
            return task.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            // remove() is true only when the task never left the queue; the worker cannot
            // start it afterwards, so a refusal is unambiguous and nothing was written.
            if (pool.remove(task)) throw new IOException("Storage busy; try again");
            return unpack(task);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Storage interrupted", interrupted);
        } catch (ExecutionException failure) {
            return unpack(failure);
        }
    }

    private <T> T submit(ExecutorService pool, String kind, Work<T> work) throws IOException {
        // A storage callback may read or write as part of its own transaction; run it inline.
        if (storageThread.get()) return kind.equals("write") ? writeDirect(work) : readDirect(work);
        return unpack(pool.submit(() -> {
            storageThread.set(Boolean.TRUE);
            try {
                return kind.equals("write") ? writeDirect(work) : readDirect(work);
            } finally {
                storageThread.remove();
            }
        }));
    }

    private static <T> T unpack(Future<T> task) throws IOException {
        try {
            return task.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Storage interrupted", interrupted);
        } catch (ExecutionException failure) {
            return unpack(failure);
        }
    }

    private static <T> T unpack(ExecutionException failure) throws IOException {
        Throwable cause = failure.getCause();
        if (cause instanceof IOException io) throw io;
        if (cause instanceof RuntimeException runtime) throw runtime;
        if (cause instanceof Error error) throw error;
        throw new IOException("Storage failed", cause);
    }

    private <T> T readDirect(Work<T> work) throws IOException {
        long start = System.nanoTime();
        boolean failed = true;
        try (Connection connection = connect()) {
            T result = work.run(connection);
            failed = false;
            return result;
        } catch (SQLException error) {
            throw StorageErrors.failure(error);
        } finally {
            StorageTelemetry.measured("read", start, failed, observer);
        }
    }

    private <T> T writeDirect(Work<T> work) throws IOException {
        long start = System.nanoTime();
        boolean failed = true;
        try (Connection connection = connect();
                Statement statement = connection.createStatement()) {
            statement.execute("BEGIN IMMEDIATE");
            try {
                T value = work.run(connection);
                statement.execute("COMMIT");
                failed = false;
                return value;
            } catch (SQLException | IOException | RuntimeException error) {
                StorageTelemetry.rollback();
                try {
                    statement.execute("ROLLBACK");
                    if (error instanceof Database.Refused) failed = false;
                } catch (SQLException rollback) {
                    error.addSuppressed(rollback);
                }
                throw error;
            }
        } catch (SQLException error) {
            throw StorageErrors.failure(error);
        } finally {
            StorageTelemetry.measured("write", start, failed, observer);
        }
    }

    /** Stop accepting work and join both dedicated pools before the final checkpoint. */
    @Override
    public void close() {
        ExecutorService stoppingWriter, stoppingReaders;
        synchronized (this) {
            closed = true;
            stoppingWriter = writer;
            stoppingReaders = readers;
            writer = null;
            readers = null;
        }
        if (stoppingWriter != null) stoppingWriter.shutdown();
        if (stoppingReaders != null) stoppingReaders.shutdown();
        try {
            if (stoppingWriter != null && !stoppingWriter.awaitTermination(5, TimeUnit.SECONDS))
                stoppingWriter.shutdownNow();
            if (stoppingReaders != null && !stoppingReaders.awaitTermination(2, TimeUnit.SECONDS))
                stoppingReaders.shutdownNow();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private int version() throws IOException {
        return read(connection -> {
            try (Statement s = connection.createStatement();
                    var r = s.executeQuery("PRAGMA user_version")) {
                r.next();
                return r.getInt(1);
            }
        });
    }

    private int applicationId() throws IOException {
        return read(connection -> {
            try (Statement s = connection.createStatement();
                    var r = s.executeQuery("PRAGMA application_id")) {
                r.next();
                return r.getInt(1);
            }
        });
    }

    private void initialize() throws IOException {
        Files.createFile(file);
        try {
            if (Files.getFileStore(file).supportsFileAttributeView("posix"))
                Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
            read(connection -> {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("PRAGMA journal_mode=WAL");
                }
                return null;
            });
            // The marker is written before the first table so a partial initialization is
            // distinguishable from a pre-0.42.0 file and can never be adopted silently.
            write(connection -> {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("PRAGMA application_id=" + SchemaMigrations.APPLICATION_ID);
                }
                return null;
            });
            write(connection -> {
                SchemaMigrations.baseline(connection);
                SchemaMigrations.apply(connection, SchemaMigrations.BASELINE);
                try (Statement statement = connection.createStatement()) {
                    statement.execute("PRAGMA user_version=" + SchemaMigrations.LATEST);
                }
                return null;
            });
        } catch (IOException | RuntimeException failure) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException ignored) {
            }
            throw failure;
        }
    }
}
