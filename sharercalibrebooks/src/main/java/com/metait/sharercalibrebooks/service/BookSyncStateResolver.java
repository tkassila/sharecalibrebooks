package com.metait.sharercalibrebooks.service;

import com.metait.sharercalibrebooks.model.BookEntry;
import com.metait.sharercalibrebooks.model.BookSyncState;
import com.metait.sharercalibrebooks.model.ClientDevice;
import com.metait.sharercalibrebooks.model.DeliveryRecord;
import com.metait.sharercalibrebooks.model.ShareStatusFilter;

import java.util.Set;

/**
 * Pure, headless resolver that computes a book's visual sync state and evaluates
 * both general and per-device sharing filters.
 */
public final class BookSyncStateResolver {

    private BookSyncStateResolver() {
    }

    public static BookSyncState resolveState(
            BookEntry entry,
            ClientDevice selectedDevice,
            DeliveryRecord deviceDelivery,
            Set<String> deviceQueuedBookUids,
            int totalDeliveredDevicesCount
    ) {
        boolean queuedIndividually = selectedDevice != null
                && deviceQueuedBookUids != null
                && deviceQueuedBookUids.contains(entry.bookUid());

        if (!entry.sharedEnabled() && !queuedIndividually) {
            return BookSyncState.EXCLUDED;
        }

        if (selectedDevice == null) {
            return totalDeliveredDevicesCount > 0
                    ? BookSyncState.NO_DEVICE_SHARED
                    : BookSyncState.NO_DEVICE_NEVER_SHARED;
        }

        if (selectedDevice.forceFullSync() || queuedIndividually) {
            return BookSyncState.QUEUED;
        }

        if (deviceDelivery == null) {
            return BookSyncState.NEW;
        }

        boolean contentChanged = !deviceDelivery.sha256().equalsIgnoreCase(entry.formatFile().sha256());
        boolean fileNameChanged = !deviceDelivery.targetFileName().equals(entry.targetFileName());
        boolean metadataChanged = deviceDelivery.metadataSha256() == null
                || !deviceDelivery.metadataSha256().equalsIgnoreCase(entry.metadataSha256());
        return (contentChanged || fileNameChanged || metadataChanged)
                ? BookSyncState.OUTDATED
                : BookSyncState.UP_TO_DATE;
    }

    public static boolean matchesFilter(
            ShareStatusFilter filter,
            BookEntry entry,
            BookSyncState state,
            ClientDevice selectedDevice,
            int totalDeliveredDevicesCount
    ) {
        if (filter == null || filter == ShareStatusFilter.ALL) {
            return true;
        }
        return switch (filter) {
            case ALL -> true;
            case SHARED_ENABLED -> entry.sharedEnabled();
            case EXCLUDED -> !entry.sharedEnabled();
            case NEVER_SHARED_ANYWHERE -> totalDeliveredDevicesCount == 0;
            case SHARED_ANYWHERE -> totalDeliveredDevicesCount > 0;
            case DEVICE_PENDING -> selectedDevice != null && state.isPendingForDevice();
            case DEVICE_NEW -> selectedDevice != null && state == BookSyncState.NEW;
            case DEVICE_OUTDATED -> selectedDevice != null && state == BookSyncState.OUTDATED;
            case DEVICE_QUEUED -> selectedDevice != null && state == BookSyncState.QUEUED;
            case DEVICE_UP_TO_DATE -> selectedDevice != null && state == BookSyncState.UP_TO_DATE;
        };
    }
}
