package org.tortodrone.storage;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * PostgreSQL engine: one serialized writer, a small reader pool and short JDBC transactions.
 *
 * <p>The writer thread preserves the commit-before-publish ordering the repositories rely on;
 * PostgreSQL supplies durability, foreign keys and row locks. There is no WAL maintenance,
 * checkpoint or local file lifecycle: the server owns the database.
 */
final class PostgresStorage implements StorageEngine {
    /** Queue-wait ceiling for a write issued while a scene or party monitor is held. */
    static final long LOCKED_WRITE_TIMEOUT_MILLIS = 1_000;

    private final StorageConfig config;
    private final String quotedSchema;
    /** Idle connections; the semaphore caps live connections at the configured size. */
    private final Deque<Connection> idle = new ConcurrentLinkedDeque<>();

    private final Semaphore connections;
    /** Session that holds the deployment lock for this process; null when unlocked. */
    private Connection deployment;

    private volatile boolean closed;
    private final ThreadLocal<Boolean> storageThread = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private ThreadPoolExecutor writer;
    private ExecutorService readers;
    private volatile Observer observer = (operation, millis, failed) -> {};

    PostgresStorage(StorageConfig config, boolean deploymentLocked) throws IOException {
        this.config = config;
        this.quotedSchema = '"' + config.schema() + '"';
        try {
            Class.forName("org.postgresql.Driver");
        } catch (ClassNotFoundException e) {
            throw new IOException("Missing bundled PostgreSQL driver", e);
        }
        prepareSchema();
        if (deploymentLocked) acquireDeployment();
        connections = new Semaphore(config.connections());
    }

    void observe(Observer value) {
        observer = java.util.Objects.requireNonNull(value);
    }

    @Override
    public String describe() {
        return "PostgreSQL schema " + config.schema() + " at " + config.displayUrl();
    }

    /** Deployment identity used wherever callers previously compared database files. */
    String identity() {
        return config.url() + "#" + config.schema();
    }

    /** Create the private schema and initialize or validate the baseline under an advisory lock. */
    private void prepareSchema() throws IOException {
        try (Connection connection = DriverManager.getConnection(config.url(), config.username(), config.password());
                Statement statement = connection.createStatement()) {
            statement.execute("CREATE SCHEMA IF NOT EXISTS " + quotedSchema);
            try (PreparedStatement lock =
                    connection.prepareStatement("SELECT pg_advisory_lock(hashtext('tortodrone'),hashtext(?))")) {
                lock.setString(1, config.schema());
                lock.execute();
            }
            try {
                statement.execute("SET search_path TO " + quotedSchema);
                boolean present;
                try (PreparedStatement lookup = connection.prepareStatement("SELECT to_regclass(?)")) {
                    lookup.setString(1, config.schema() + ".schema_migrations");
                    try (ResultSet row = lookup.executeQuery()) {
                        row.next();
                        present = row.getString(1) != null;
                    }
                }
                if (!present) initialize(connection);
                else verify(connection);
            } finally {
                try (PreparedStatement unlock =
                        connection.prepareStatement("SELECT pg_advisory_unlock(hashtext('tortodrone'),hashtext(?))")) {
                    unlock.setString(1, config.schema());
                    unlock.execute();
                } catch (SQLException ignored) {
                    // Closing the connection releases the session lock as well.
                }
            }
        } catch (SQLException error) {
            throw unavailable(error);
        }
    }

    /**
     * One running server per schema. The advisory lock lives on its own session, so a second
     * process pointed at the same schema is refused before it can queue writes.
     */
    private void acquireDeployment() throws IOException {
        try {
            deployment = open();
            try (PreparedStatement statement = deployment.prepareStatement(
                    "SELECT pg_try_advisory_lock(hashtext('tortodrone-deployment'),hashtext(?))")) {
                statement.setString(1, config.schema());
                try (ResultSet row = statement.executeQuery()) {
                    row.next();
                    if (!row.getBoolean(1))
                        throw new IOException("Another server already uses PostgreSQL schema "
                                + config.schema()
                                + "; stop it or choose a different storage-schema");
                }
            }
        } catch (SQLException | IOException failure) {
            try {
                if (deployment != null) deployment.close();
            } catch (SQLException rollback) {
                failure.addSuppressed(rollback);
            }
            deployment = null;
            if (failure instanceof IOException io) throw io;
            throw unavailable(failure);
        }
    }

    private void initialize(Connection connection) throws IOException {
        try {
            connection.setAutoCommit(false);
            SchemaMigrations.baseline(connection);
            connection.commit();
        } catch (SQLException | IOException | RuntimeException failure) {
            try {
                connection.rollback();
            } catch (SQLException rollback) {
                failure.addSuppressed(rollback);
            }
            throw failure instanceof IOException io ? io : unavailable(failure);
        } finally {
            try {
                connection.setAutoCommit(true);
            } catch (SQLException ignored) {
            }
        }
    }

    private void verify(Connection connection) throws IOException {
        int version;
        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery("SELECT version FROM schema_migrations ORDER BY version DESC LIMIT 1")) {
            if (!rows.next()) throw new IOException("Unsupported PostgreSQL schema: no baseline recorded");
            version = rows.getInt(1);
        } catch (SQLException error) {
            throw StorageErrors.failure(error);
        }
        try (PreparedStatement statement =
                connection.prepareStatement("SELECT value FROM metadata WHERE key='application'")) {
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next() || !"tortodrone".equals(row.getString(1)))
                    throw new IOException("Unsupported PostgreSQL schema: not created by this build");
            }
        } catch (SQLException error) {
            throw StorageErrors.failure(error);
        }
        if (version != SchemaMigrations.LATEST)
            throw new IOException("Unsupported PostgreSQL schema " + version + "; expected "
                    + SchemaMigrations.LATEST
                    + ". Saved data was not changed; this build only supports PostgreSQL databases it created.");
    }

    private Connection open() throws IOException {
        try {
            Connection connection = DriverManager.getConnection(config.url(), config.username(), config.password());
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET search_path TO " + quotedSchema);
                statement.execute("SET application_name TO 'tortodrone'");
            }
            connection.setAutoCommit(true);
            return connection;
        } catch (SQLException error) {
            throw unavailable(error);
        }
    }

    private Connection borrow() throws IOException {
        if (closed) throw new IOException("Storage is closed");
        try {
            if (!connections.tryAcquire(5, TimeUnit.SECONDS)) throw new IOException("Storage busy; try again");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Storage interrupted", interrupted);
        }
        Connection reused = idle.pollFirst();
        try {
            if (reused == null) return open();
            if (reused.isClosed() || !reused.isValid(1)) {
                reused.close();
                return open();
            }
            return reused;
        } catch (SQLException stale) {
            try {
                reused.close();
            } catch (SQLException ignored) {
            }
            connections.release();
            throw unavailable(stale);
        } catch (IOException | RuntimeException failure) {
            connections.release();
            throw failure;
        }
    }

    private void release(Connection connection, boolean healthy) {
        if (connection == null) return;
        if (!healthy || closed || !idle.offerFirst(connection)) {
            try {
                connection.close();
            } catch (SQLException ignored) {
            }
        }
        connections.release();
    }

    /** One platform writer thread; PostgreSQL transactions never run on a session virtual thread. */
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
        if (storageThread.get()) return readDirect(work);
        return submit(readers(), false, work);
    }

    @Override
    public <T> T write(Work<T> work) throws IOException {
        if (closed) throw new IOException("Storage is closed");
        if (storageThread.get()) return writeDirect(work);
        return submit(writer(), true, work);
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
        ThreadPoolExecutor executor = writer();
        var task = new FutureTask<T>(() -> {
            storageThread.set(Boolean.TRUE);
            try {
                return writeDirect(work);
            } finally {
                storageThread.remove();
            }
        });
        executor.execute(task);
        try {
            return task.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            // remove() is true only when the task never left the queue; the worker cannot
            // start it afterwards, so a refusal is unambiguous and nothing was written.
            if (executor.remove(task)) throw new IOException("Storage busy; try again");
            return unpack(task);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Storage interrupted", interrupted);
        } catch (ExecutionException failure) {
            return unpack(failure);
        }
    }

    private <T> T submit(ExecutorService executor, boolean write, Work<T> work) throws IOException {
        return unpack(executor.submit(() -> {
            storageThread.set(Boolean.TRUE);
            try {
                return write ? writeDirect(work) : readDirect(work);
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
        Connection connection = borrow();
        try {
            T result = work.run(connection);
            failed = false;
            return result;
        } catch (SQLException error) {
            throw StorageErrors.failure(error);
        } finally {
            release(connection, true);
            StorageTelemetry.measured("read", start, failed, observer);
        }
    }

    private <T> T writeDirect(Work<T> work) throws IOException {
        long start = System.nanoTime();
        boolean failed = true;
        Connection connection = borrow();
        boolean healthy = true;
        try {
            connection.setAutoCommit(false);
            try {
                T value = work.run(connection);
                connection.commit();
                failed = false;
                return value;
            } catch (SQLException | IOException | RuntimeException error) {
                StorageTelemetry.rollback();
                try {
                    connection.rollback();
                    // Only a driver fault (SQLException) or an unexpected runtime fault is a
                    // storage failure. A plain IOException from the transaction body is the
                    // domain refusing the operation (unknown item, policy check): the rollback
                    // is expected, so counts as a rollback, not a failed database operation.
                    if (error instanceof IOException) failed = false;
                } catch (SQLException rollback) {
                    healthy = false;
                    error.addSuppressed(rollback);
                }
                throw error;
            }
        } catch (SQLException error) {
            throw StorageErrors.failure(error);
        } finally {
            if (healthy) {
                try {
                    connection.setAutoCommit(true);
                } catch (SQLException reset) {
                    healthy = false;
                }
            }
            release(connection, healthy);
            StorageTelemetry.measured("write", start, failed, observer);
        }
    }

    @Override
    public long databaseBytes() throws IOException {
        return read(connection -> {
            try (Statement statement = connection.createStatement();
                    ResultSet row = statement.executeQuery("SELECT pg_database_size(current_database())")) {
                row.next();
                return row.getLong(1);
            }
        });
    }

    /**
     * Logical snapshot of this deployment's schema using {@code pg_dump}.
     *
     * <p>Install the PostgreSQL client tools beside the server or point
     * {@code TORTODRONE_PG_DUMP} at the binary. The target must not already exist.
     */
    @Override
    public Path backup(Path target) throws IOException {
        Path normalized = target.toAbsolutePath().normalize();
        Files.createDirectories(normalized.getParent());
        if (Files.exists(normalized)) throw new IOException("Backup target already exists: " + normalized);
        URI uri;
        try {
            uri = URI.create(config.url().substring("jdbc:".length()));
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Cannot derive pg_dump connection details from storage-url", invalid);
        }
        String host = uri.getHost();
        String database = uri.getPath() == null ? "" : uri.getPath().replaceFirst("^/", "");
        if (host == null || database.isBlank())
            throw new IOException("storage-url must name a host and database for pg_dump");
        String executable = System.getenv("TORTODRONE_PG_DUMP");
        if (executable == null || executable.isBlank()) executable = "pg_dump";
        List<String> command = new ArrayList<>(List.of(
                executable,
                "--no-owner",
                "--no-privileges",
                "--format=custom",
                "--schema=" + config.schema(),
                "--file=" + normalized,
                "--host=" + host,
                "--port=" + (uri.getPort() < 0 ? 5432 : uri.getPort()),
                "--username=" + config.username(),
                "--dbname=" + database));
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        builder.environment().put("PGPASSWORD", config.password());
        Process process;
        try {
            process = builder.start();
        } catch (IOException missing) {
            throw new IOException(
                    "pg_dump is required for PostgreSQL backups; install the client tools or set TORTODRONE_PG_DUMP",
                    missing);
        }
        String output;
        try {
            output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
            if (!process.waitFor(5, TimeUnit.MINUTES)) {
                process.destroyForcibly();
                throw new IOException("pg_dump did not finish within five minutes");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException("Backup interrupted", interrupted);
        }
        if (process.exitValue() != 0)
            throw new IOException(
                    "pg_dump failed (" + process.exitValue() + "): " + (output.isBlank() ? "no diagnostics" : output));
        return normalized;
    }

    /** Stop accepting work and join both dedicated pools before closing pooled connections. */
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
        closePool();
    }

    private void closePool() {
        if (deployment != null) {
            try {
                deployment.close();
            } catch (SQLException ignored) {
            }
            deployment = null;
        }
        Connection connection;
        while ((connection = idle.pollFirst()) != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
            }
        }
    }

    private static IOException unavailable(SQLException error) {
        return new IOException(
                "PostgreSQL storage unavailable; check storage-url, credentials and that the server is running", error);
    }

    private static IOException unavailable(Exception error) {
        return error instanceof SQLException sql ? unavailable(sql) : new IOException("Storage unavailable", error);
    }
}
