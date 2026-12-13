package com.metait.sharercalibrebooks.model;

/**
 * Visual and logical synchronization state of a book relative to the active device
 * (or globally when no device is selected).
 */
public enum BookSyncState {
    TRANSFERRING,
    NEW,
    OUTDATED,
    QUEUED,
    UP_TO_DATE,
    EXCLUDED,
    NO_DEVICE_NEVER_SHARED,
    NO_DEVICE_SHARED;

    public boolean isPendingForDevice() {
        return this == TRANSFERRING || this == NEW || this == OUTDATED || this == QUEUED;
    }
}
