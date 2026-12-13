package com.metait.sharercalibrebooks.model.api;

/**
 * Request payload for POST /api/v1/pin/{pin}/clients/{clientId}/sync/complete.
 */
public record CompleteSyncRequest(
        String syncId
) {
}
