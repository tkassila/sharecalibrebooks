package com.metait.sharercalibrebooks.model.api;

/**
 * Standard JSON error payload returned by HTTP endpoints.
 */
public record ErrorResponse(
        String error,
        String message
) {
}
