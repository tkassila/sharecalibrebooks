package com.metait.sharercalibrebooks.model.api;

import java.time.Instant;
import java.util.List;

/**
 * Response payload for POST /api/v1/pin/{pin}/clients/{clientId}/sync.
 */
public record SyncResponse(
        String syncId,
        Instant serverTime,
        boolean pinRotated,
        int totalSharedCount,
        int alreadyDeliveredCount,
        List<SyncBookItem> items
) {
}
