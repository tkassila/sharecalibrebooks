package com.metait.sharercalibrebooks.model;

/**
 * Explains why a book entry was included in a client sync manifest.
 * METADATA_UPDATED means the book file bytes and filename are unchanged, so the client
 * only updates calibre_metadata.json without re-downloading the binary file.
 */
public enum SyncReason {
    NEW,
    UPDATED,
    METADATA_UPDATED,
    FORCE_ALL
}
