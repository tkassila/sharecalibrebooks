package com.metait.sharercalibrebooks.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Resolved book + format entry with full read-only Calibre metadata ready for catalog display and client sync.
 */
public record BookEntry(
        String bookUid,
        long libraryId,
        String libraryName,
        long calibreId,
        String calibreUuid,
        String title,
        String normalizedTitle,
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
        Instant calibreLastModified,
        BookFormatFile formatFile,
        String targetFileName,
        String metadataSha256,
        boolean sharedEnabled
) {
    public String authorsDisplay() {
        return authors == null || authors.isEmpty() ? "" : String.join(", ", authors);
    }

    public BookFormat format() {
        return formatFile.format();
    }
}
