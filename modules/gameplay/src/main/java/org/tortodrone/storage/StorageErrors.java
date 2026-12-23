package org.tortodrone.storage;

import java.io.IOException;
import java.sql.SQLException;

/** Maps a driver failure to the stable exceptions the rest of the server reasons about. */
final class StorageErrors {
    private StorageErrors() {}

    static IOException failure(SQLException error) {
        String state = error.getSQLState();
        String message = error.getMessage() == null ? "" : error.getMessage();
        if ("40001".equals(state) || "40P01".equals(state) || "55006".equals(state)) {
            StorageTelemetry.busyError();
            return new IOException("Storage busy; try again", error);
        }
        if ("23505".equals(state)) {
            if (message.contains("global_knight_names")) return new Database.KnightNameInUse(error);
            if (message.contains("accounts_name_key_key")) return new IOException("Account already exists", error);
        }
        if ("53300".equals(state) || state != null && state.startsWith("08"))
            return new IOException(
                    "PostgreSQL storage unavailable; check storage-url, credentials and that the server is running",
                    error);
        return new IOException("Database operation failed; existing data was not replaced", error);
    }
}
