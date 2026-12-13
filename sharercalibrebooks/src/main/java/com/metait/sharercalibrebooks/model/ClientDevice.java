package com.metait.sharercalibrebooks.model;

import java.time.Instant;

/**
 * Registered client device identified by a persistent device UUID (never by IP address).
 * Carries optimistic locking metadata ({@code version} and {@code updatedAt}).
 */
public record ClientDevice(
        String clientId,
        String deviceName,
        String deviceModel,
        Instant lastSeenAt,
        boolean forceFullSync,
        long version,
        Instant updatedAt
) {
    public ClientDevice(
            String clientId,
            String deviceName,
            Instant lastSeenAt,
            boolean forceFullSync
    ) {
        this(clientId, deviceName, null, lastSeenAt, forceFullSync, 1L, lastSeenAt);
    }

    public ClientDevice(
            String clientId,
            String deviceName,
            String deviceModel,
            Instant lastSeenAt,
            boolean forceFullSync
    ) {
        this(clientId, deviceName, deviceModel, lastSeenAt, forceFullSync, 1L, lastSeenAt);
    }

    /**
     * Returns a concise display label combining friendly name and hardware model when distinct.
     */
    public String displayLabel() {
        String name = (deviceName == null || deviceName.isBlank()) ? clientId : deviceName.trim();
        if (deviceModel == null || deviceModel.isBlank()) {
            return name;
        }
        String model = deviceModel.trim();
        if (name.equalsIgnoreCase(model) || model.toLowerCase().startsWith(name.toLowerCase())) {
            return model;
        }
        return name + " (" + model + ")";
    }
}
