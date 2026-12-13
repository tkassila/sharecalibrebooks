package com.metait.sharercalibrebooks.service;

import com.metait.sharercalibrebooks.model.BookEntry;
import com.metait.sharercalibrebooks.model.ClientDevice;
import com.metait.sharercalibrebooks.model.DeliveryRecord;
import com.metait.sharercalibrebooks.model.SyncReason;
import com.metait.sharercalibrebooks.model.api.ClientLocalFile;
import com.metait.sharercalibrebooks.model.api.SyncBookItem;
import com.metait.sharercalibrebooks.model.api.SyncRequest;
import com.metait.sharercalibrebooks.repository.ShareStateRepository;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Computes which books should be delivered to the currently active client device,
 * tracks devices connected during the current server session, and records per-device delivery state.
 */
public final class SyncDecisionService {

    public record SyncPlan(
            ClientDevice client,
            boolean targetedAsActive,
            int totalSharedCount,
            int alreadyDeliveredCount,
            List<SyncBookItem> items,
            Set<String> expectedBookUids
    ) {
    }

    private final CatalogService catalogService;
    private final ShareStateRepository stateRepository;
    private final ReentrantLock sessionLock = new ReentrantLock();
    private final Set<String> sessionClientIds = new LinkedHashSet<>();
    private final Map<String, Long> activeSyncClientVersions = new HashMap<>();
    private String activeClientId;

    public SyncDecisionService(CatalogService catalogService, ShareStateRepository stateRepository) {
        this.catalogService = catalogService;
        this.stateRepository = stateRepository;
    }

    /**
     * Registers a PIN-authenticated client in the current server session and calculates its sync manifest.
     * When multiple devices have connected during this session, book transfers are directed only to
     * the single active target device selected in the GUI.
     */
    public SyncPlan buildSyncPlan(String clientId, String pinInPath, SyncRequest request) throws IOException {
        Instant now = Instant.now();
        String deviceName = request != null ? request.deviceName() : clientId;
        String deviceModel = request != null ? request.deviceModel() : null;
        ClientDevice client = stateRepository.upsertClient(clientId, deviceName, deviceModel, now);

        boolean isTargetDevice;
        sessionLock.lock();
        try {
            sessionClientIds.add(clientId);
            if (activeClientId == null) {
                activeClientId = clientId;
            }
            isTargetDevice = activeClientId.equals(clientId);
            if (isTargetDevice) {
                activeSyncClientVersions.put(clientId, client.version());
            }
        } finally {
            sessionLock.unlock();
        }

        if (!isTargetDevice) {
            // Device is registered in the current session list so the user can select it as active,
            // but book copying remains directed to the currently selected active device.
            return new SyncPlan(client, false, 0, 0, List.of(), Set.of());
        }

        List<BookEntry> catalog = catalogService.refreshCatalog();
        Set<String> explicitlyQueuedUids = stateRepository.listQueuedBookUidsForClient(clientId);

        // Collect client-reported SHA-256 hashes and verified on-disk filenames in /Books (or SAF)
        Set<String> clientLocalShas = new HashSet<>();
        if (request != null && request.localFiles() != null) {
            for (ClientLocalFile localFile : request.localFiles()) {
                if (localFile != null && localFile.sha256() != null && !localFile.sha256().isBlank()) {
                    clientLocalShas.add(localFile.sha256().trim().toLowerCase());
                }
            }
        }
        boolean inventoryVerified = request != null && request.hasVerifiedInventory();
        Set<String> existingLowerFileNames = new HashSet<>();
        if (inventoryVerified && request.existingFileNames() != null) {
            for (String fileName : request.existingFileNames()) {
                if (fileName != null && !fileName.isBlank()) {
                    existingLowerFileNames.add(fileName.trim().toLowerCase(java.util.Locale.ROOT));
                }
            }
        }

        List<SyncBookItem> items = new ArrayList<>();
        Set<String> expectedBookUids = new HashSet<>();
        int totalSharedCount = 0;
        int alreadyDeliveredCount = 0;

        for (BookEntry entry : catalog) {
            boolean explicitlyQueued = explicitlyQueuedUids.contains(entry.bookUid());
            if (!entry.sharedEnabled() && !explicitlyQueued) {
                continue;
            }
            totalSharedCount++;
            Optional<SyncReason> reasonOpt = decideReason(
                    client,
                    entry,
                    explicitlyQueued,
                    clientLocalShas,
                    inventoryVerified,
                    existingLowerFileNames,
                    now
            );
            if (reasonOpt.isEmpty()) {
                alreadyDeliveredCount++;
                continue;
            }
            SyncReason reason = reasonOpt.get();
            expectedBookUids.add(entry.bookUid());
            items.add(new SyncBookItem(
                    entry.bookUid(),
                    entry.libraryName(),
                    entry.calibreId(),
                    entry.calibreUuid(),
                    entry.title(),
                    entry.authors(),
                    entry.series(),
                    entry.seriesIndex(),
                    entry.tags(),
                    entry.description(),
                    entry.publisher(),
                    entry.languages(),
                    entry.pubDate(),
                    entry.identifiers(),
                    entry.rating(),
                    entry.hasCover(),
                    entry.format().extension(),
                    entry.targetFileName(),
                    entry.formatFile().fileSize(),
                    entry.formatFile().sha256(),
                    entry.metadataSha256(),
                    entry.calibreLastModified(),
                    reason.name(),
                    "/api/v1/pin/" + pinInPath + "/books/" + entry.bookUid() + "/download"
            ));
        }

        if (client.forceFullSync() && items.isEmpty()) {
            // Optimistically clear force_full_sync only if the client row has not been updated mid-sync
            stateRepository.setForceFullSyncIfUnchanged(clientId, false, client.version());
        }

        return new SyncPlan(client, true, totalSharedCount, alreadyDeliveredCount, items, expectedBookUids);
    }

    private Optional<SyncReason> decideReason(
            ClientDevice client,
            BookEntry entry,
            boolean explicitlyQueued,
            Set<String> clientLocalShas,
            boolean inventoryVerified,
            Set<String> existingLowerFileNames,
            Instant now
    ) {
        if (client.forceFullSync()) {
            return Optional.of(SyncReason.FORCE_ALL);
        }

        // First and foremost: if the client verified its /Books (or SAF) folder and this book file
        // is NOT physically present on the device, it MUST be downloaded again (never skipped or metadata-only).
        boolean presentOnClientDisk = !inventoryVerified
                || existingLowerFileNames.contains(entry.targetFileName().toLowerCase(java.util.Locale.ROOT));

        Optional<DeliveryRecord> previousOpt = stateRepository.findDelivery(
                client.clientId(),
                entry.bookUid(),
                entry.normalizedTitle(),
                entry.format()
        );

        if (!presentOnClientDisk) {
            return Optional.of(previousOpt.isPresent() ? SyncReason.UPDATED : SyncReason.NEW);
        }

        if (explicitlyQueued) {
            return Optional.of(previousOpt.isPresent() ? SyncReason.UPDATED : SyncReason.NEW);
        }

        String currentSha = entry.formatFile().sha256().toLowerCase();

        if (previousOpt.isEmpty()) {
            // If the client already holds exact byte-identical copy on disk, skip binary download
            // and only send METADATA_UPDATED so calibre_metadata.json stays complete.
            if (presentOnClientDisk && clientLocalShas.contains(currentSha)) {
                return Optional.of(SyncReason.METADATA_UPDATED);
            }
            return Optional.of(SyncReason.NEW);
        }

        DeliveryRecord previous = previousOpt.get();

        // Determine if server's book file bytes or target filename changed since last delivery
        boolean contentChanged = !previous.sha256().equalsIgnoreCase(entry.formatFile().sha256());
        boolean fileNameChanged = !previous.targetFileName().equals(entry.targetFileName());
        boolean metadataChanged = previous.metadataSha256() == null
                || !previous.metadataSha256().equalsIgnoreCase(entry.metadataSha256());
        boolean mtimeNewer = entry.formatFile().lastModifiedEpochMs() > previous.fileMtimeEpochMs();
        boolean calibreModNewer = entry.calibreLastModified() != null
                && previous.calibreLastModified() != null
                && entry.calibreLastModified().isAfter(previous.calibreLastModified());

        if (contentChanged || fileNameChanged) {
            return Optional.of(SyncReason.UPDATED);
        }

        if (metadataChanged) {
            // Same file bytes & filename, but Calibre SQL metadata changed: client only updates metadata JSON
            return Optional.of(SyncReason.METADATA_UPDATED);
        }

        // Same file bytes and metadata (even if Calibre ID or timestamp changed): optimistically refresh
        // delivery reference without ever overwriting a newer concurrent ACK
        if (previous.calibreId() != entry.calibreId() || mtimeNewer || calibreModNewer) {
            stateRepository.updateDeliveryIfUnchanged(
                    previous,
                    entry.libraryId(),
                    entry.calibreId(),
                    entry.normalizedTitle(),
                    entry.format(),
                    entry.targetFileName(),
                    entry.formatFile().sha256(),
                    entry.metadataSha256(),
                    entry.formatFile().lastModifiedEpochMs(),
                    entry.calibreLastModified(),
                    previous.sharedAt()
            );
        }
        return Optional.empty();
    }

    /**
     * Records a client's acknowledgement of a downloaded book file and clears any pending resend queue entry.
     */
    public boolean recordDeliveryAck(
            String clientId,
            String bookUid,
            String reportedSha256,
            boolean ok,
            boolean allSessionItemsAcked
    ) {
        if (!ok) {
            return false;
        }
        Optional<BookEntry> entryOpt = catalogService.findByBookUid(bookUid);
        if (entryOpt.isEmpty()) {
            return false;
        }
        BookEntry entry = entryOpt.get();
        if (reportedSha256 != null
                && !reportedSha256.isBlank()
                && !reportedSha256.equalsIgnoreCase(entry.formatFile().sha256())) {
            return false;
        }

        stateRepository.recordDelivery(
                clientId,
                entry.bookUid(),
                entry.libraryId(),
                entry.calibreId(),
                entry.normalizedTitle(),
                entry.format(),
                entry.targetFileName(),
                entry.formatFile().sha256(),
                entry.metadataSha256(),
                entry.formatFile().lastModifiedEpochMs(),
                entry.calibreLastModified(),
                Instant.now()
        );
        stateRepository.clearQueuedBookForClient(clientId, bookUid);

        if (allSessionItemsAcked) {
            Long expectedClientVersion;
            sessionLock.lock();
            try {
                expectedClientVersion = activeSyncClientVersions.remove(clientId);
            } finally {
                sessionLock.unlock();
            }
            if (expectedClientVersion != null) {
                // Only clear force_full_sync if the user did not trigger a newer force-sync during this transfer
                stateRepository.setForceFullSyncIfUnchanged(clientId, false, expectedClientVersion);
            } else {
                stateRepository.setForceFullSync(clientId, false);
            }
        }
        return true;
    }

    /**
     * Lists only clients that have connected with a valid PIN during the current server/JavaFX session.
     */
    public List<ClientDevice> listSessionClients() {
        List<String> ids;
        sessionLock.lock();
        try {
            ids = new ArrayList<>(sessionClientIds);
        } finally {
            sessionLock.unlock();
        }
        List<ClientDevice> result = new ArrayList<>(ids.size());
        for (String id : ids) {
            stateRepository.findClient(id).ifPresent(result::add);
        }
        return result;
    }

    public String getActiveClientId() {
        sessionLock.lock();
        try {
            return activeClientId;
        } finally {
            sessionLock.unlock();
        }
    }

    public void setActiveClientId(String clientId) {
        sessionLock.lock();
        try {
            this.activeClientId = clientId;
        } finally {
            sessionLock.unlock();
        }
    }

    /**
     * Removes all devices from the current server session's active devices list
     * while preserving persistent delivery history in share_state.db.
     */
    public void clearSessionClients() {
        sessionLock.lock();
        try {
            sessionClientIds.clear();
            activeSyncClientVersions.clear();
            activeClientId = null;
        } finally {
            sessionLock.unlock();
        }
    }

    public List<ClientDevice> listAllHistoricalClients() {
        return stateRepository.listClients();
    }

    public Optional<ClientDevice> findClient(String clientId) {
        return stateRepository.findClient(clientId);
    }

    public boolean isClientConnectedInSession(String clientId) {
        if (clientId == null) {
            return false;
        }
        sessionLock.lock();
        try {
            return sessionClientIds.contains(clientId);
        } finally {
            sessionLock.unlock();
        }
    }

    /**
     * Deletes an offline historical client and its delivery records.
     * Refuses deletion if the client is currently connected in the active session.
     */
    public boolean deleteHistoricalClient(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return false;
        }
        sessionLock.lock();
        try {
            if (sessionClientIds.contains(clientId)) {
                return false;
            }
        } finally {
            sessionLock.unlock();
        }
        return stateRepository.deleteClient(clientId);
    }

    public java.util.Map<String, Integer> countDeliveriesByClientId() {
        return stateRepository.countDeliveriesByClientId();
    }

    public List<DeliveryRecord> listDeliveriesForClient(String clientId) {
        return stateRepository.listDeliveriesForClient(clientId);
    }

    public Set<String> listQueuedBookUidsForClient(String clientId) {
        return stateRepository.listQueuedBookUidsForClient(clientId);
    }

    public java.util.Map<String, Integer> countDeliveredClientsByBookUid() {
        return stateRepository.countDeliveredClientsByBookUid();
    }

    public void setForceFullSync(String clientId, boolean force) {
        stateRepository.setForceFullSync(clientId, force);
    }

    /**
     * Explicitly queues a specific book to be shared or re-updated to the selected device on its next sync.
     */
    public void queueBookForClient(String clientId, String bookUid) {
        stateRepository.queueBookForClient(clientId, bookUid, Instant.now());
    }

    public void clearDelivery(String clientId, String bookUid) {
        stateRepository.clearDelivery(clientId, bookUid);
    }
}
