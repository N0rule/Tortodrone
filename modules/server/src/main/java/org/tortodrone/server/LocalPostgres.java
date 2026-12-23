package org.tortodrone.server;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.tortodrone.storage.StorageConfig;

/**
 * PostgreSQL bundled with the server for deployments that do not run their own database.
 *
 * <p>The cluster and the extracted binaries live under {@code data/postgres}; the server listens
 * on loopback with a fresh data directory per deployment, so operators never install or
 * administer PostgreSQL. A previous process that was killed may leave its postmaster running;
 * startup stops that orphan before taking the data directory again.
 */
final class LocalPostgres implements AutoCloseable {
    static final String DIRECTORY = "postgres";
    private static final String DATABASE = "tortodrone";
    private static final String USERNAME = "tortodrone";
    private static final String ADMIN_DATABASE = "postgres";
    private static final String ADMIN_USERNAME = "postgres";

    private final EmbeddedPostgres server;
    private final StorageConfig config;

    private LocalPostgres(EmbeddedPostgres server, StorageConfig config) {
        this.server = server;
        this.config = config;
    }

    /** Start or reuse the deployment's private cluster and return the target for the server. */
    static LocalPostgres start(Path dataDirectory, String schema, int connections) throws IOException {
        Path root = dataDirectory.resolve(DIRECTORY).toAbsolutePath().normalize();
        Path cluster = root.resolve("cluster");
        Path binaries = root.resolve("binaries");
        Path log = dataDirectory.resolve("logs").resolve("postgres.log");
        Files.createDirectories(cluster);
        Files.createDirectories(binaries);
        Files.createDirectories(log.getParent());
        recoverCluster(cluster);
        EmbeddedPostgres server;
        try {
            server = EmbeddedPostgres.builder()
                    .setOverrideWorkingDirectory(binaries.toFile())
                    .setDataDirectory(cluster.toFile())
                    .setCleanDataDirectory(false)
                    .setOutputRedirector(ProcessBuilder.Redirect.appendTo(log.toFile()))
                    .start();
        } catch (IOException | RuntimeException failed) {
            throw new IOException(
                    "Bundled PostgreSQL could not start; see " + log
                            + " (set storage-mode: external to use your own server)",
                    failed);
        }
        try {
            provision(server);
            return new LocalPostgres(
                    server,
                    new StorageConfig(server.getJdbcUrl(USERNAME, DATABASE), USERNAME, "", schema, connections));
        } catch (SQLException | RuntimeException failed) {
            closeQuietly(server);
            throw new IOException("Bundled PostgreSQL could not be prepared; see " + log, failed);
        }
    }

    StorageConfig config() {
        return config;
    }

    int port() {
        return server.getPort();
    }

    /** Stop the private cluster; the shutdown hook covers a process that exits without closing. */
    @Override
    public void close() {
        closeQuietly(server);
    }

    private static void closeQuietly(EmbeddedPostgres server) {
        try {
            server.close();
        } catch (IOException ignored) {
            // The next start recovers a cluster that did not stop cleanly.
        }
    }

    /**
     * Delete a stale postmaster lock or stop an orphaned postmaster from a killed server process.
     * The deployment lease guarantees another live server cannot own this data directory.
     */
    private static void recoverCluster(Path cluster) throws IOException {
        Path lock = cluster.resolve("postmaster.pid");
        if (!Files.exists(lock)) return;
        List<String> lines;
        try {
            lines = Files.readAllLines(lock);
        } catch (IOException unreadable) {
            Files.deleteIfExists(lock);
            return;
        }
        long pid = parsePid(lines.isEmpty() ? "" : lines.get(0));
        if (pid > 0) {
            Optional<ProcessHandle> running = ProcessHandle.of(pid).filter(ProcessHandle::isAlive);
            if (running.isPresent()) stopOrphan(running.get(), cluster);
        }
        Files.deleteIfExists(lock);
    }

    private static void stopOrphan(ProcessHandle process, Path cluster) throws IOException {
        String command = process.info().commandLine().orElse("");
        if (!command.isEmpty() && !command.contains(cluster.toString()))
            throw new IOException(
                    "PostgreSQL data directory " + cluster + " is used by another process (" + process.pid() + ")");
        process.destroy();
        try {
            process.onExit().get(20, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while stopping the previous PostgreSQL process", interrupted);
        } catch (ExecutionException failed) {
            throw new IOException("Could not stop the previous PostgreSQL process", failed.getCause());
        } catch (TimeoutException stubborn) {
            process.destroyForcibly();
            try {
                process.onExit().get(10, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while stopping the previous PostgreSQL process", interrupted);
            } catch (ExecutionException | TimeoutException failed) {
                throw new IOException("The previous PostgreSQL process did not stop", failed);
            }
        }
    }

    private static long parsePid(String line) {
        try {
            return Long.parseLong(line.strip());
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }

    /** The bundled cluster starts empty; create the role and database the server connects to. */
    private static void provision(EmbeddedPostgres server) throws SQLException {
        try (Connection connection =
                DriverManager.getConnection(server.getJdbcUrl(ADMIN_USERNAME, ADMIN_DATABASE), ADMIN_USERNAME, "")) {
            if (!exists(connection, "SELECT 1 FROM pg_roles WHERE rolname = ?", USERNAME))
                execute(connection, "CREATE ROLE \"" + USERNAME + "\" LOGIN");
            if (!exists(connection, "SELECT 1 FROM pg_database WHERE datname = ?", DATABASE))
                execute(connection, "CREATE DATABASE \"" + DATABASE + "\" OWNER \"" + USERNAME + "\"");
        }
    }

    private static boolean exists(Connection connection, String query, String value) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setString(1, value);
            try (ResultSet row = statement.executeQuery()) {
                return row.next();
            }
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
