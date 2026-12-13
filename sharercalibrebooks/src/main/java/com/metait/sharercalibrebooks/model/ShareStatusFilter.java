package com.metait.sharercalibrebooks.model;

/**
 * Filter options for viewing books by general sharing state or per-device delivery state.
 */
public enum ShareStatusFilter {
    ALL(false, "filter.status.all"),
    SHARED_ENABLED(false, "filter.status.sharedEnabled"),
    EXCLUDED(false, "filter.status.excluded"),
    NEVER_SHARED_ANYWHERE(false, "filter.status.neverSharedAnywhere"),
    SHARED_ANYWHERE(false, "filter.status.sharedAnywhere"),
    DEVICE_PENDING(true, "filter.status.devicePending"),
    DEVICE_NEW(true, "filter.status.deviceNew"),
    DEVICE_OUTDATED(true, "filter.status.deviceOutdated"),
    DEVICE_QUEUED(true, "filter.status.deviceQueued"),
    DEVICE_UP_TO_DATE(true, "filter.status.deviceUpToDate");

    private final boolean deviceSpecific;
    private final String i18nKey;

    ShareStatusFilter(boolean deviceSpecific, String i18nKey) {
        this.deviceSpecific = deviceSpecific;
        this.i18nKey = i18nKey;
    }

    public boolean isDeviceSpecific() {
        return deviceSpecific;
    }

    public String i18nKey() {
        return i18nKey;
    }
}
