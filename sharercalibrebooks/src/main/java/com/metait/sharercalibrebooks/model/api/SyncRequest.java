package com.metait.sharercalibrebooks.model.api;

import java.time.Instant;
import java.util.List;

/**
 * Request payload for POST /api/v1/pin/{pin}/clients/{clientId}/sync.
 * When inventoryVerified is true, existingFileNames lists the actual book files currently present
 * in the client's destination folder (/Books or SAF) so missing files are re-downloaded.
 */
public record SyncRequest(
        String deviceName,
        String deviceModel,
        String appVersion,
        Instant lastSyncAt,
        List<ClientLocalFile> localFiles,
        Boolean inventoryVerified,
        List<String> existingFileNames
) {
    public SyncRequest(
            String deviceName,
            String appVersion,
            Instant lastSyncAt,
            List<ClientLocalFile> localFiles
    ) {
        this(deviceName, null, appVersion, lastSyncAt, localFiles, false, List.of());
    }

    public SyncRequest(
            String deviceName,
            String appVersion,
            Instant lastSyncAt,
            List<ClientLocalFile> localFiles,
            Boolean inventoryVerified,
            List<String> existingFileNames
    ) {
        this(deviceName, null, appVersion, lastSyncAt, localFiles, inventoryVerified, existingFileNames);
    }

    public boolean hasVerifiedInventory() {
        return Boolean.TRUE.equals(inventoryVerified);
    }
}
