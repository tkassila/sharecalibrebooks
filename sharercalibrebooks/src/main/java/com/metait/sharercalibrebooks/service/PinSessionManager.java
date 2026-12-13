package com.metait.sharercalibrebooks.service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * Manages one-time rotating 6-digit sync PIN codes.
 * Each sync session requires the current server-generated PIN as an HTTP path segment.
 * Once claimed by a sync call, no other sync can reuse the PIN; when the session completes
 * (or immediately on an empty sync), the PIN is burned and rotated to a fresh random value.
 */
public final class PinSessionManager {

    public record SyncSession(
            String syncId,
            String pin,
            String clientId,
            Set<String> expectedBookUids,
            Set<String> ackedBookUids,
            Instant createdAt,
            Instant lastActivityAt,
            Instant expiresAt
    ) {
        public boolean isExpired(Instant now, Duration inactivityTimeout) {
            return now.isAfter(expiresAt) || now.isAfter(lastActivityAt.plus(inactivityTimeout));
        }

        public boolean isInactivityExpired(Instant now, Duration inactivityTimeout) {
            return now.isAfter(lastActivityAt.plus(inactivityTimeout)) && !now.isAfter(expiresAt);
        }

        public SyncSession touch(Instant now) {
            return new SyncSession(
                    syncId, pin, clientId, expectedBookUids, ackedBookUids, createdAt, now, expiresAt);
        }

        public boolean allExpectedAcknowledged() {
            return ackedBookUids.containsAll(expectedBookUids);
        }
    }

    public record ClaimResult(
            String syncId,
            boolean pinRotated
    ) {
    }

    public record SessionSnapshot(
            String clientId,
            int totalExpectedCount,
            int ackedCount
    ) {
    }

    public record ExpiredSessionInfo(
            String clientId,
            String newPin,
            boolean inactivityExpired
    ) {
    }

    private static final Duration DEFAULT_SESSION_TTL = Duration.ofMinutes(30);
    private static final Duration DEFAULT_INACTIVITY_TIMEOUT = Duration.ofMinutes(3);

    private final SecureRandom secureRandom = new SecureRandom();
    private final ReentrantLock lock = new ReentrantLock();
    private final List<Consumer<String>> pinListeners = new CopyOnWriteArrayList<>();
    private final Duration sessionTtl;
    private final Duration inactivityTimeout;

    private String activePin;
    private SyncSession activeSession;

    public PinSessionManager() {
        this(DEFAULT_SESSION_TTL, DEFAULT_INACTIVITY_TIMEOUT);
    }

    public PinSessionManager(Duration sessionTtl) {
        this(sessionTtl, DEFAULT_INACTIVITY_TIMEOUT);
    }

    public PinSessionManager(Duration sessionTtl, Duration inactivityTimeout) {
        this.sessionTtl = sessionTtl;
        this.inactivityTimeout = inactivityTimeout;
        this.activePin = generateDifferentPin(null);
    }

    public Duration getInactivityTimeout() {
        return inactivityTimeout;
    }

    public boolean hasActiveSession() {
        lock.lock();
        try {
            expireSessionIfNeeded(Instant.now());
            return activeSession != null;
        } finally {
            lock.unlock();
        }
    }

    public Optional<SessionSnapshot> getActiveSessionSnapshot() {
        lock.lock();
        try {
            expireSessionIfNeeded(Instant.now());
            if (activeSession == null) {
                return Optional.empty();
            }
            return Optional.of(new SessionSnapshot(
                    activeSession.clientId(),
                    activeSession.expectedBookUids().size(),
                    activeSession.ackedBookUids().size()
            ));
        } finally {
            lock.unlock();
        }
    }

    /**
     * Checks whether the active sync session has exceeded either its inactivity timeout or max TTL.
     * If expired, clears the session, rotates the PIN, notifies PIN listeners, and returns expiry details.
     */
    public Optional<ExpiredSessionInfo> expireIfTimedOut() {
        ExpiredSessionInfo info = null;
        lock.lock();
        try {
            Instant now = Instant.now();
            if (activeSession != null && activeSession.isExpired(now, inactivityTimeout)) {
                String expiredClientId = activeSession.clientId();
                boolean byInactivity = activeSession.isInactivityExpired(now, inactivityTimeout);
                activeSession = null;
                activePin = generateDifferentPin(activePin);
                info = new ExpiredSessionInfo(expiredClientId, activePin, byInactivity);
            }
        } finally {
            lock.unlock();
        }
        if (info != null) {
            notifyListeners(info.newPin());
        }
        return Optional.ofNullable(info);
    }

    public String getCurrentPin() {
        lock.lock();
        try {
            expireSessionIfNeeded(Instant.now());
            return activePin;
        } finally {
            lock.unlock();
        }
    }

    public void addPinChangeListener(Consumer<String> listener) {
        pinListeners.add(listener);
    }

    public void removePinChangeListener(Consumer<String> listener) {
        pinListeners.remove(listener);
    }

    /**
     * Manually invalidates any active session and rotates immediately to a new random PIN.
     */
    public String rotatePinManually() {
        String newPin;
        lock.lock();
        try {
            activeSession = null;
            activePin = generateDifferentPin(activePin);
            newPin = activePin;
        } finally {
            lock.unlock();
        }
        notifyListeners(newPin);
        return newPin;
    }

    /**
     * Validates that the supplied PIN matches the currently unclaimed server PIN.
     */
    public boolean canClaimPin(String candidatePin) {
        if (candidatePin == null || candidatePin.isBlank()) {
            return false;
        }
        lock.lock();
        try {
            expireSessionIfNeeded(Instant.now());
            return activeSession == null && activePin.equals(candidatePin.trim());
        } finally {
            lock.unlock();
        }
    }

    /**
     * Claims the current PIN for a single sync session.
     * If there are no items to download, immediately burns and rotates the PIN.
     */
    public Optional<ClaimResult> claimPinForSync(String candidatePin, String clientId, Set<String> expectedBookUids) {
        String rotatedPinToNotify = null;
        ClaimResult result;
        lock.lock();
        try {
            Instant now = Instant.now();
            expireSessionIfNeeded(now);
            if (candidatePin == null || activeSession != null || !activePin.equals(candidatePin.trim())) {
                return Optional.empty();
            }

            String syncId = UUID.randomUUID().toString();
            if (expectedBookUids.isEmpty()) {
                // Nothing to download: burn the PIN immediately so the next sync requires a fresh PIN.
                activePin = generateDifferentPin(activePin);
                rotatedPinToNotify = activePin;
                result = new ClaimResult(syncId, true);
            } else {
                activeSession = new SyncSession(
                        syncId,
                        activePin,
                        clientId,
                        Set.copyOf(expectedBookUids),
                        new HashSet<>(),
                        now,
                        now,
                        now.plus(sessionTtl)
                );
                result = new ClaimResult(syncId, false);
            }
        } finally {
            lock.unlock();
        }
        if (rotatedPinToNotify != null) {
            notifyListeners(rotatedPinToNotify);
        }
        return Optional.of(result);
    }

    /**
     * Returns a lightweight snapshot of the active sync session matching the supplied PIN, if any.
     */
    public Optional<SessionSnapshot> getActiveSessionForPin(String candidatePin) {
        if (candidatePin == null || candidatePin.isBlank()) {
            return Optional.empty();
        }
        lock.lock();
        try {
            expireSessionIfNeeded(Instant.now());
            if (activeSession == null || !activeSession.pin().equals(candidatePin.trim())) {
                return Optional.empty();
            }
            return Optional.of(new SessionSnapshot(
                    activeSession.clientId(),
                    activeSession.expectedBookUids().size(),
                    activeSession.ackedBookUids().size()
            ));
        } finally {
            lock.unlock();
        }
    }

    /**
     * Checks whether the given PIN belongs to the currently claimed, non-expired sync session
     * and authorizes downloading the specified bookUid.
     */
    public boolean isDownloadAuthorized(String candidatePin, String bookUid) {
        if (candidatePin == null || bookUid == null) {
            return false;
        }
        lock.lock();
        try {
            Instant now = Instant.now();
            expireSessionIfNeeded(now);
            if (activeSession == null || !activeSession.pin().equals(candidatePin.trim())) {
                return false;
            }
            if (!activeSession.expectedBookUids().contains(bookUid)) {
                return false;
            }
            activeSession = activeSession.touch(now);
            return true;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Validates an ACK request and records the acknowledged book inside the active session.
     * Returns empty if unauthorized, or Optional<Boolean> indicating whether all expected
     * session items have now been acknowledged.
     */
    public Optional<Boolean> recordAck(String candidatePin, String clientId, String syncId, String bookUid, boolean ok) {
        if (candidatePin == null || clientId == null || bookUid == null) {
            return Optional.empty();
        }
        lock.lock();
        try {
            Instant now = Instant.now();
            expireSessionIfNeeded(now);
            if (activeSession == null
                    || !activeSession.pin().equals(candidatePin.trim())
                    || !activeSession.clientId().equals(clientId)) {
                return Optional.empty();
            }
            if (syncId != null && !syncId.isBlank() && !activeSession.syncId().equals(syncId)) {
                return Optional.empty();
            }
            activeSession = activeSession.touch(now);
            if (ok) {
                activeSession.ackedBookUids().add(bookUid);
            }
            return Optional.of(activeSession.allExpectedAcknowledged());
        } finally {
            lock.unlock();
        }
    }

    /**
     * Completes the claimed sync session, burns the used PIN, and rotates to a new PIN.
     */
    public boolean completeSessionAndRotate(String candidatePin, String clientId, String syncId) {
        String newPin;
        lock.lock();
        try {
            expireSessionIfNeeded(Instant.now());
            if (activeSession == null
                    || !activeSession.pin().equals(candidatePin.trim())
                    || !activeSession.clientId().equals(clientId)) {
                return false;
            }
            if (syncId != null && !syncId.isBlank() && !activeSession.syncId().equals(syncId)) {
                return false;
            }
            activeSession = null;
            activePin = generateDifferentPin(activePin);
            newPin = activePin;
        } finally {
            lock.unlock();
        }
        notifyListeners(newPin);
        return true;
    }

    private void expireSessionIfNeeded(Instant now) {
        if (activeSession != null && activeSession.isExpired(now, inactivityTimeout)) {
            activeSession = null;
            activePin = generateDifferentPin(activePin);
            String rotated = activePin;
            // Notify listeners asynchronously outside critical path if needed; safe under CopyOnWriteArrayList
            notifyListeners(rotated);
        }
    }

    private String generateDifferentPin(String previousPin) {
        String candidate;
        do {
            int number = 100_000 + secureRandom.nextInt(900_000);
            candidate = Integer.toString(number);
        } while (candidate.equals(previousPin));
        return candidate;
    }

    private void notifyListeners(String newPin) {
        for (Consumer<String> listener : pinListeners) {
            try {
                listener.accept(newPin);
            } catch (Exception ignored) {
            }
        }
    }
}
