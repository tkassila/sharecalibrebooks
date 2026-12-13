package com.metait.sharercalibrebooks.model.api;

/**
 * Response payload for POST /api/v1/pin/{pin}/clients/{clientId}/sync/complete.
 */
public record CompleteSyncResponse(
        boolean completed,
        boolean pinRotated
) {
}
