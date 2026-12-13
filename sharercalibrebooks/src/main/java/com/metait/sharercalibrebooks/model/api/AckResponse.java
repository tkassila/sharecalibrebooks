package com.metait.sharercalibrebooks.model.api;

/**
 * Response payload for POST /api/v1/pin/{pin}/clients/{clientId}/ack.
 */
public record AckResponse(
        boolean recorded,
        String bookUid
) {
}
