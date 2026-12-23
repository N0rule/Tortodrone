package org.tortodrone.storage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Server (or disposable test) PostgreSQL target.
 *
 * <p>The production server reads every value from {@code config/server.yml}. Convenience
 * constructors that receive a data directory derive a stable schema name from that directory
 * so isolated test deployments can share one PostgreSQL server without seeing each other's
 * rows; the packaged server always passes the configured target explicitly.
 */
public record StorageConfig(String url, String username, String password, String schema, int connections) {
    public static final String DEFAULT_URL = "jdbc:postgresql://127.0.0.1:5432/tortodrone";
    public static final String DEFAULT_USERNAME = "tortodrone";
    public static final String DEFAULT_PASSWORD = "tortodrone";
    public static final String DEFAULT_SCHEMA = "tortodrone";
    public static final int DEFAULT_CONNECTIONS = 8;

    public static final String ENV_URL = "TORTODRONE_STORAGE_URL";
    public static final String ENV_USERNAME = "TORTODRONE_STORAGE_USERNAME";
    public static final String ENV_PASSWORD = "TORTODRONE_STORAGE_PASSWORD";
    public static final String ENV_SCHEMA = "TORTODRONE_STORAGE_SCHEMA";

    public StorageConfig {
        if (url == null || url.isBlank()) throw new IllegalArgumentException("A PostgreSQL JDBC URL is required");
        if (!url.startsWith("jdbc:postgresql://"))
            throw new IllegalArgumentException("storage-url must be a jdbc:postgresql:// URL");
        if (username == null || username.isBlank()) throw new IllegalArgumentException("A PostgreSQL user is required");
        if (password == null) password = "";
        if (schema == null || !schema.matches("[a-z][a-z0-9_]{0,62}"))
            throw new IllegalArgumentException("storage-schema must match [a-z][a-z0-9_]{0,62}");
        if (connections < 2 || connections > 64)
            throw new IllegalArgumentException("storage-connections must be from 2 to 64");
    }

    /** The configured or environment-provided server target, without a per-directory schema. */
    public static StorageConfig environment() {
        return new StorageConfig(
                setting(ENV_URL, "tortodrone.storage.url", DEFAULT_URL),
                setting(ENV_USERNAME, "tortodrone.storage.username", DEFAULT_USERNAME),
                setting(ENV_PASSWORD, "tortodrone.storage.password", DEFAULT_PASSWORD),
                setting(ENV_SCHEMA, "tortodrone.storage.schema", DEFAULT_SCHEMA),
                DEFAULT_CONNECTIONS);
    }

    /**
     * A stable private schema for one deployment/test data directory. A PostgreSQL server can
     * host many isolated stores; the path alone selects which one, never ambient state.
     */
    public static StorageConfig forDirectory(Path directory) {
        StorageConfig base = environment();
        return base.withSchema(
                "td_" + key(directory.toAbsolutePath().normalize().toString()));
    }

    public StorageConfig withSchema(String value) {
        return new StorageConfig(url, username, password, value, connections);
    }

    public StorageConfig withConnections(int value) {
        return new StorageConfig(url, username, password, schema, value);
    }

    /** Never render the password, even if it was embedded in the URL. */
    public String displayUrl() {
        int at = url.indexOf('@');
        int scheme = url.indexOf("://");
        if (at < 0 || scheme < 0 || at < scheme) return url;
        return url.substring(0, scheme + 3) + url.substring(at + 1);
    }

    private static String setting(String environment, String property, String fallback) {
        String value = System.getenv(environment);
        if (value == null || value.isBlank()) value = System.getProperty(property);
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String key(String path) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(path.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    @Override
    public String toString() {
        return "StorageConfig[url=" + displayUrl() + ", schema=" + schema + ", connections=" + connections + "]";
    }
}
