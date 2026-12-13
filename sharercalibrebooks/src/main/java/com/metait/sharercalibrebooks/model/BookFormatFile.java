package com.metait.sharercalibrebooks.model;

import java.nio.file.Path;

/**
 * Concrete e-book file on disk belonging to a Calibre book record.
 */
public record BookFormatFile(
        BookFormat format,
        Path filePath,
        long fileSize,
        long lastModifiedEpochMs,
        String sha256
) {
}
