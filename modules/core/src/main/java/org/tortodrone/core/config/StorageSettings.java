package org.tortodrone.core.config;

/**
 * PostgreSQL target for persistent game and WebUI state.
 *
 * <p>The server refuses to start when the target is unreachable or the schema was not created by
 * this build. Environment variables ({@code TORTODRONE_STORAGE_*}) seed the defaults so isolated
 * integration runs can point at a disposable server without editing the deployment config.
 */
public record StorageSettings(String url, String username, String password, String schema, int connections) {
    public static final String ENV_URL = "TORTODRONE_STORAGE_URL";
    public static final String ENV_USERNAME = "TORTODRONE_STORAGE_USERNAME";
    public static final String ENV_PASSWORD = "TORTODRONE_STORAGE_PASSWORD";
    public static final String ENV_SCHEMA = "TORTODRONE_STORAGE_SCHEMA";

    public static final String DEFAULT_URL = "jdbc:postgresql://127.0.0.1:5432/tortodrone";
    public static final String DEFAULT_USERNAME = "tortodrone";
    public static final String DEFAULT_PASSWORD = "tortodrone";
    public static final String DEFAULT_SCHEMA = "tortodrone";
    public static final int DEFAULT_CONNECTIONS = 8;

    /** Defaults for callers that do not load the YAML configuration (wire and unit fixtures). */
    public static final StorageSettings DEFAULTS = new StorageSettings(
            setting(ENV_URL, "tortodrone.storage.url", DEFAULT_URL),
            setting(ENV_USERNAME, "tortodrone.storage.username", DEFAULT_USERNAME),
            setting(ENV_PASSWORD, "tortodrone.storage.password", DEFAULT_PASSWORD),
            setting(ENV_SCHEMA, "tortodrone.storage.schema", DEFAULT_SCHEMA),
            DEFAULT_CONNECTIONS);

    public StorageSettings {
        if (url == null || url.isBlank() || !url.startsWith("jdbc:postgresql://"))
            throw new IllegalArgumentException("storage-url must be a jdbc:postgresql:// URL");
        if (username == null || username.isBlank()) throw new IllegalArgumentException("storage-username is required");
        if (password == null) password = "";
        if (schema == null || !schema.matches("[a-z][a-z0-9_]{0,62}"))
            throw new IllegalArgumentException("storage-schema must match [a-z][a-z0-9_]{0,62}");
        if (connections < 2 || connections > 64)
            throw new IllegalArgumentException("storage-connections must be from 2 to 64");
    }

    private static String setting(String environment, String property, String fallback) {
        String value = System.getenv(environment);
        if (value == null || value.isBlank()) value = System.getProperty(property);
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
