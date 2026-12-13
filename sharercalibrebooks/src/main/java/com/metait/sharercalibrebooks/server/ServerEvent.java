package com.metait.sharercalibrebooks.server;

import java.time.Instant;

/**
 * Structured event emitted by the HTTP server for UI logging and live refresh.
 */
public record ServerEvent(
        Instant timestamp,
        Type type,
        String clientId,
        String details,
        String bookUid,
        String fileName,
        int completedCount,
        int totalCount,
        Boolean ok
) {
    public ServerEvent(
            Instant timestamp,
            Type type,
            String clientId,
            String details
    ) {
        this(timestamp, type, clientId, details, null, null, 0, 0, null);
    }

    public enum Type {
        SERVER_STARTED,
        SERVER_STOPPED,
        PIN_ROTATED,
        SYNC_STARTED,
        BOOK_DOWNLOADED,
        BOOK_ACKED,
        SYNC_COMPLETED,
        SYNC_TIMED_OUT,
        AUTH_REJECTED,
        ERROR
    }
}
