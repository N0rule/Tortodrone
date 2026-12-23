package org.tortodrone.support;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Disposable PostgreSQL server for the standalone unit and integration suites.
 *
 * <p>Tortodrone persists to PostgreSQL, so tests need a real server. This fixture starts (or
 * reuses) one small container and points {@code StorageConfig} at it. Every data directory
 * derives its own schema, so isolated test programs never share rows. Set
 * {@code TORTODRONE_STORAGE_URL} to use an existing server instead.
 */
public final class PostgresFixture {
    public static final String CONTAINER = "tortodrone-test-postgres";
    public static final int PORT = 55432;
    public static final String DATABASE = "tortodrone";
    public static final String USERNAME = "tortodrone";
    public static final String PASSWORD = "tortodrone";
    public static final String IMAGE = "postgres:17";
    public static final String URL = "jdbc:postgresql://127.0.0.1:" + PORT + "/" + DATABASE;

    private static boolean ready;

    private PostgresFixture() {}

    /** Make the test server reachable and publish its coordinates for {@code StorageConfig}. */
    public static synchronized void ensure() {
        if (ready) return;
        boolean external =
                System.getenv("TORTODRONE_STORAGE_URL") != null || System.getProperty("tortodrone.storage.url") != null;
        if (!external) {
            System.setProperty("tortodrone.storage.url", URL);
            System.setProperty("tortodrone.storage.username", USERNAME);
            System.setProperty("tortodrone.storage.password", PASSWORD);
        }
        if (!accepts()) {
            if (external) throw new IllegalStateException("TORTODRONE_STORAGE_URL is not reachable: " + url());
            startContainer();
            waitUntilReady();
        }
        ready = true;
    }

    /** Environment for a child server process launched by an integration test. */
    public static Map<String, String> environment() {
        ensure();
        var environment = new LinkedHashMap<String, String>();
        environment.put("TORTODRONE_STORAGE_URL", url());
        environment.put("TORTODRONE_STORAGE_USERNAME", username());
        environment.put("TORTODRONE_STORAGE_PASSWORD", password());
        return environment;
    }

    /** Raw connection to the schema derived for {@code directory}, with its search_path set. */
    public static java.sql.Connection connection(java.nio.file.Path directory) throws java.sql.SQLException {
        ensure();
        var config = org.tortodrone.storage.StorageConfig.forDirectory(directory);
        var connection = DriverManager.getConnection(config.url(), config.username(), config.password());
        try (var statement = connection.createStatement()) {
            statement.execute("SET search_path TO " + config.schema());
        }
        return connection;
    }

    /** Raw connection to the schema an open {@link org.tortodrone.storage.Database} uses. */
    public static java.sql.Connection connection(org.tortodrone.storage.Database database)
            throws java.sql.SQLException {
        String identity = database.identity();
        int split = identity.lastIndexOf('#');
        var connection = DriverManager.getConnection(identity.substring(0, split), username(), password());
        try (var statement = connection.createStatement()) {
            statement.execute("SET search_path TO " + identity.substring(split + 1));
        }
        return connection;
    }

    private static String url() {
        return setting("TORTODRONE_STORAGE_URL", "tortodrone.storage.url", URL);
    }

    private static String username() {
        return setting("TORTODRONE_STORAGE_USERNAME", "tortodrone.storage.username", USERNAME);
    }

    private static String password() {
        return setting("TORTODRONE_STORAGE_PASSWORD", "tortodrone.storage.password", PASSWORD);
    }

    /** Environment first, then a system property, then the disposable-container default. */
    private static String setting(String environment, String property, String fallback) {
        String value = System.getenv(environment);
        if (value == null || value.isBlank()) value = System.getProperty(property);
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static boolean accepts() {
        try (var connection = DriverManager.getConnection(url(), username(), password())) {
            return connection.isValid(2);
        } catch (Exception unavailable) {
            return false;
        }
    }

    private static void startContainer() {
        if (running()) return;
        if (exists()) {
            run(List.of("docker", "start", CONTAINER), "start " + CONTAINER);
            return;
        }
        run(
                List.of(
                        "docker",
                        "run",
                        "-d",
                        "--name",
                        CONTAINER,
                        "-e",
                        "POSTGRES_USER=" + USERNAME,
                        "-e",
                        "POSTGRES_PASSWORD=" + PASSWORD,
                        "-e",
                        "POSTGRES_DB=" + DATABASE,
                        "-p",
                        "127.0.0.1:" + PORT + ":5432",
                        IMAGE),
                "create " + CONTAINER);
    }

    private static boolean exists() {
        return docker(List.of("docker", "inspect", CONTAINER)).exitCode() == 0;
    }

    private static boolean running() {
        Result result = docker(List.of("docker", "inspect", "-f", "{{.State.Running}}", CONTAINER));
        return result.exitCode() == 0
                && new String(result.output(), StandardCharsets.UTF_8).strip().equals("true");
    }

    private static void waitUntilReady() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
        while (System.nanoTime() < deadline) {
            if (accepts()) return;
            try {
                Thread.sleep(250);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for PostgreSQL", interrupted);
            }
        }
        throw new IllegalStateException("PostgreSQL container " + CONTAINER + " did not become ready at " + url());
    }

    private static void run(List<String> command, String action) {
        Result result = docker(command);
        if (result.exitCode() != 0)
            throw new IllegalStateException("Could not " + action + " (" + String.join(" ", command) + "): "
                    + new String(result.output(), StandardCharsets.UTF_8).strip()
                    + "\nPostgreSQL is required for the test suite; install Docker or set TORTODRONE_STORAGE_URL.");
    }

    private static Result docker(List<String> command) {
        try {
            var builder = new ProcessBuilder(command).redirectErrorStream(true);
            Process process = builder.start();
            byte[] output;
            try (var stream = process.getInputStream()) {
                output = stream.readAllBytes();
            }
            if (!process.waitFor(120, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException("docker did not answer within two minutes");
            }
            return new Result(process.exitValue(), output);
        } catch (IOException missing) {
            throw new IllegalStateException(
                    "Docker is required to start the disposable PostgreSQL test server; "
                            + "install Docker or set TORTODRONE_STORAGE_URL",
                    missing);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running docker", interrupted);
        }
    }

    private record Result(int exitCode, byte[] output) {}
}
