package com.metait.sharercalibrebooks.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Loads and saves application settings to a JSON file in the user's configuration directory.
 */
public final class AppConfigStore {
    private final Path configFile;
    private final ObjectMapper objectMapper;

    public AppConfigStore(Path configFile) {
        this.configFile = configFile;
        this.objectMapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    }

    public static Path defaultConfigDir() {
        String xdgConfig = System.getenv("XDG_CONFIG_HOME");
        if (xdgConfig != null && !xdgConfig.isBlank()) {
            return Path.of(xdgConfig, "sharercalibrebooks");
        }
        return Path.of(System.getProperty("user.home"), ".config", "sharercalibrebooks");
    }

    public static Path defaultDataDir() {
        String xdgData = System.getenv("XDG_DATA_HOME");
        if (xdgData != null && !xdgData.isBlank()) {
            return Path.of(xdgData, "sharercalibrebooks");
        }
        return Path.of(System.getProperty("user.home"), ".local", "share", "sharercalibrebooks");
    }

    public AppConfig load() {
        if (!Files.exists(configFile)) {
            return AppConfig.defaults();
        }
        try {
            AppConfig loaded = objectMapper.readValue(configFile.toFile(), AppConfig.class);
            int safePort = (loaded.port() > 0 && loaded.port() <= 65535) ? loaded.port() : AppConfig.DEFAULT_PORT;
            String safeLang = ("en".equalsIgnoreCase(loaded.language())) ? "en" : "fi";
            String safeName = (loaded.serverName() == null || loaded.serverName().isBlank())
                    ? AppConfig.DEFAULT_SERVER_NAME
                    : loaded.serverName().trim();
            return new AppConfig(safePort, safeLang, safeName, loaded.autoStartServer());
        } catch (IOException e) {
            return AppConfig.defaults();
        }
    }

    public void save(AppConfig config) throws IOException {
        Path parent = configFile.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        objectMapper.writeValue(configFile.toFile(), config);
    }
}
