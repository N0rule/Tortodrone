package org.tortodrone.storage;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * Connection and transaction lifecycle for the game store, independent of its SQL dialect.
 *
 * <p>Every repository takes a {@link Connection} through {@link #read}/{@link #write}; the
 * engine owns pooling, ordering and rollback. A dialect (PostgreSQL server) supplies
 * connections, schema initialization and its operator commands.
 */
public interface StorageEngine extends AutoCloseable {
    @FunctionalInterface
    interface Work<T> {
        T run(Connection connection) throws SQLException, IOException;
    }

    @FunctionalInterface
    interface Observer {
        void completed(String operation, long millis, boolean failed);
    }

    <T> T read(Work<T> work) throws IOException;

    <T> T write(Work<T> work) throws IOException;

    /** Write with a bounded wait for the dedicated writer to start it. */
    <T> T writeBounded(long timeoutMillis, Work<T> work) throws IOException;

    /** One operator-facing line describing the live backend for startup logs. */
    String describe();

    /** Size of the open database, reported for operator status only. */
    long databaseBytes() throws IOException;

    /** Consistent operator snapshot; the target must not exist. */
    Path backup(Path target) throws IOException;

    @Override
    void close();
}
