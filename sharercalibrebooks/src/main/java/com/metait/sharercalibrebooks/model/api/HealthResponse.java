package com.metait.sharercalibrebooks.model.api;

import java.time.Instant;

/**
 * Response payload for GET /api/v1/health.
 */
public record HealthResponse(
        String status,
        int apiVersion,
        String serverName,
        Instant serverTime
) {
}
