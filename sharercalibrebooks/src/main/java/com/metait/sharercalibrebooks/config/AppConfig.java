package com.metait.sharercalibrebooks.config;

/**
 * Persistent application preferences stored outside Calibre libraries.
 */
public record AppConfig(
        int port,
        String language,
        String serverName,
        boolean autoStartServer
) {
    public static final int DEFAULT_PORT = 8080;
    public static final String DEFAULT_LANGUAGE = "fi";
    public static final String DEFAULT_SERVER_NAME = "ShareCalibreBooks";

    public static AppConfig defaults() {
        return new AppConfig(DEFAULT_PORT, DEFAULT_LANGUAGE, DEFAULT_SERVER_NAME, true);
    }

    public AppConfig withPort(int newPort) {
        return new AppConfig(newPort, language, serverName, autoStartServer);
    }

    public AppConfig withLanguage(String newLanguage) {
        return new AppConfig(port, newLanguage, serverName, autoStartServer);
    }

    public AppConfig withServerName(String newServerName) {
        return new AppConfig(port, language, newServerName, autoStartServer);
    }
}
