package com.metait.sharercalibrebooks.model;

import java.nio.file.Path;

/**
 * Represents a configured Calibre library directory.
 */
public record CalibreLibrary(
        long id,
        String name,
        Path rootPath,
        boolean enabled
) {
    public Path metadataDbPath() {
        return rootPath.resolve("metadata.db");
    }
}
