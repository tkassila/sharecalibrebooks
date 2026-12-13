package com.metait.sharercalibrebooks.model.api;

/**
 * Request payload for POST /api/v1/pin/{pin}/clients/{clientId}/ack.
 */
public record AckRequest(
        String syncId,
        String bookUid,
        String format,
        String sha256,
        String metadataSha256,
        String status,
        String error
) {
    public AckRequest(String syncId, String bookUid, String format, String sha256, String status, String error) {
        this(syncId, bookUid, format, sha256, null, status, error);
    }
}
