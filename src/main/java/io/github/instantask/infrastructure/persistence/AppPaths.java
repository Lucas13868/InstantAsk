package io.github.instantask.infrastructure.persistence;

import java.nio.file.Path;

public final class AppPaths {

    public static final String APP_DIR_NAME = "InstantAsk";
    public static final String DATABASE_FILE_NAME = "instantask.db";

    private AppPaths() {
    }

    public static Path defaultDataDirectory() {
        String appData = System.getenv("APPDATA");
        if (appData != null && !appData.isBlank()) {
            return Path.of(appData, APP_DIR_NAME);
        }
        String userHome = System.getProperty("user.home", ".");
        return Path.of(userHome, ".instantask");
    }

    public static Path databasePath(Path dataDirectory) {
        return dataDirectory.resolve(DATABASE_FILE_NAME);
    }
}
