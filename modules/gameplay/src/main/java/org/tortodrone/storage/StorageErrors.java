package org.tortodrone.storage;

import java.io.IOException;
import java.sql.SQLException;

/** Maps a driver failure to the stable exceptions the rest of the server reasons about. */
final class StorageErrors {
    private StorageErrors() {}

    static IOException failure(SQLException error) {
        String message = error.getMessage();
        if (message != null
                && (error.getErrorCode() == 5
                        || error.getErrorCode() == 6
                        || message.contains("SQLITE_BUSY")
                        || message.contains("database is locked"))) StorageTelemetry.busyError();
        if (message != null && message.contains("UNIQUE constraint failed: knights.name_key"))
            return new Database.KnightNameInUse(error);
        if (message != null && message.contains("accounts.name_key"))
            return new IOException("Account already exists", error);
        return new IOException("Database operation failed; existing data was not replaced", error);
    }
}
