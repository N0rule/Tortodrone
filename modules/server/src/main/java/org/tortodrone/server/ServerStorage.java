package org.tortodrone.server;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Consumer;
import org.tortodrone.core.config.StorageSettings;
import org.tortodrone.storage.StorageConfig;

/**
 * Resolve the deployment's durable-state target: the bundled database or the configured server.
 *
 * <p>The bundled cluster outlives individual world restarts and is closed with this handle.
 */
final class ServerStorage implements AutoCloseable {
    private final LocalPostgres local;
    private final StorageConfig config;

    private ServerStorage(LocalPostgres local, StorageConfig config) {
        this.local = local;
        this.config = config;
    }

    static ServerStorage open(Path dataDirectory, StorageSettings settings, Consumer<String> notice)
            throws IOException {
        if (!settings.local())
            return new ServerStorage(
                    null,
                    new StorageConfig(
                            settings.url(),
                            settings.username(),
                            settings.password(),
                            settings.schema(),
                            settings.connections()));
        LocalPostgres local = LocalPostgres.start(dataDirectory, settings.schema(), settings.connections());
        notice.accept("Managed PostgreSQL: schema " + settings.schema() + " on 127.0.0.1:" + local.port() + " (data: "
                + dataDirectory.resolve(LocalPostgres.DIRECTORY) + ")");
        return new ServerStorage(local, local.config());
    }

    StorageConfig config() {
        return config;
    }

    @Override
    public void close() {
        if (local != null) local.close();
    }
}
