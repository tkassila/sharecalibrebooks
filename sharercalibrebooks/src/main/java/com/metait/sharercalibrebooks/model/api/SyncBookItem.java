package com.metait.sharercalibrebooks.model.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Single book item returned inside a Phase 1 sync manifest, including full Calibre SQL metadata
 * for generating /Books/calibre_metadata.json on the client.
 */
public record SyncBookItem(
        String bookUid,
        String libraryName,
        long calibreId,
        String calibreUuid,
        String title,
        List<String> authors,
        String series,
        Double seriesIndex,
        List<String> tags,
        String description,
        String publisher,
        List<String> languages,
        Instant pubDate,
        Map<String, String> identifiers,
        Double rating,
        boolean hasCover,
        String format,
        String targetFileName,
        long fileSize,
        String sha256,
        String metadataSha256,
        Instant modifiedAt,
        String reason,
        String downloadPath
) {
}
