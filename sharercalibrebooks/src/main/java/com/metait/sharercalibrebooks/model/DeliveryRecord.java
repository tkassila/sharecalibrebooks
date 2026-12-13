package com.metait.sharercalibrebooks.model;

import java.time.Instant;

/**
 * Persistent record of a specific book file and metadata version delivered and acknowledged by a client device.
 * Carries optimistic locking metadata ({@code version} and {@code updatedAt}).
 */
public record DeliveryRecord(
        long id,
        String clientId,
        String bookUid,
        long libraryId,
        long calibreId,
        String normalizedTitle,
        BookFormat format,
        String targetFileName,
        String sha256,
        String metadataSha256,
        long fileMtimeEpochMs,
        Instant calibreLastModified,
        Instant sharedAt,
        long version,
        Instant updatedAt
) {
    public DeliveryRecord(
            long id,
            String clientId,
            String bookUid,
            long libraryId,
            long calibreId,
            String normalizedTitle,
            BookFormat format,
            String targetFileName,
            String sha256,
            String metadataSha256,
            long fileMtimeEpochMs,
            Instant calibreLastModified,
            Instant sharedAt
    ) {
        this(
                id,
                clientId,
                bookUid,
                libraryId,
                calibreId,
                normalizedTitle,
                format,
                targetFileName,
                sha256,
                metadataSha256,
                fileMtimeEpochMs,
                calibreLastModified,
                sharedAt,
                1L,
                sharedAt
        );
    }
}
