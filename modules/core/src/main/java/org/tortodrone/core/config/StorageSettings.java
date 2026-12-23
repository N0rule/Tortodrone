package org.tortodrone.core.config;

/**
 * PostgreSQL target for persistent game and WebUI state.
 *
 * <p>{@link Mode#LOCAL} runs a private PostgreSQL bundled beside the server and stores it under
 * {@code data/postgres}, so a fresh deployment needs no database installation. {@link
 * Mode#EXTERNAL} connects to the server named by {@code storage-url} with the configured
 * credentials. Environment variables ({@code TORTODRONE_STORAGE_*}) select and seed an external
 * target for isolated integration runs without editing the deployment config.
 */
public record StorageSettings(Mode mode, String url, String username, String password, String schema, int connections) {
    /** Where the durable state lives: inside the deployment or on an operator-run server. */
    public enum Mode {
        LOCAL,
        EXTERNAL
    }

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
            Mode.LOCAL,
            "",
            setting(ENV_USERNAME, "tortodrone.storage.username", DEFAULT_USERNAME),
            setting(ENV_PASSWORD, "tortodrone.storage.password", DEFAULT_PASSWORD),
            setting(ENV_SCHEMA, "tortodrone.storage.schema", DEFAULT_SCHEMA),
            DEFAULT_CONNECTIONS);

    public StorageSettings {
        if (mode == null) throw new IllegalArgumentException("storage-mode is required");
        if (url == null) url = "";
        if (mode == Mode.EXTERNAL && (url.isBlank() || !url.startsWith("jdbc:postgresql://")))
            throw new IllegalArgumentException(
                    "storage-url must be a jdbc:postgresql:// URL when storage-mode is external");
        if (username == null || username.isBlank()) throw new IllegalArgumentException("storage-username is required");
        if (password == null) password = "";
        if (schema == null || !schema.matches("[a-z][a-z0-9_]{0,62}"))
            throw new IllegalArgumentException("storage-schema must match [a-z][a-z0-9_]{0,62}");
        if (connections < 2 || connections > 64)
            throw new IllegalArgumentException("storage-connections must be from 2 to 64");
    }

    /** The bundled database is used, so the URL and credentials in this record are not consulted. */
    public boolean local() {
        return mode == Mode.LOCAL;
    }

    private static String setting(String environment, String property, String fallback) {
        String value = System.getenv(environment);
        if (value == null || value.isBlank()) value = System.getProperty(property);
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
