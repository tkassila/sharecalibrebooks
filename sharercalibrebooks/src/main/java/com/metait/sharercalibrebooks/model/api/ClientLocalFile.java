package com.metait.sharercalibrebooks.model.api;

/**
 * Local file metadata optionally reported by a client in POST /sync.
 */
public record ClientLocalFile(
        String fileName,
        long fileSize,
        String sha256
) {
}
