package com.metait.sharercalibrebooks.server;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.metait.sharercalibrebooks.model.BookEntry;
import com.metait.sharercalibrebooks.model.api.AckRequest;
import com.metait.sharercalibrebooks.model.api.AckResponse;
import com.metait.sharercalibrebooks.model.api.CompleteSyncRequest;
import com.metait.sharercalibrebooks.model.api.CompleteSyncResponse;
import com.metait.sharercalibrebooks.model.api.ErrorResponse;
import com.metait.sharercalibrebooks.model.api.HealthResponse;
import com.metait.sharercalibrebooks.model.api.SyncRequest;
import com.metait.sharercalibrebooks.model.api.SyncResponse;
import com.metait.sharercalibrebooks.service.CatalogService;
import com.metait.sharercalibrebooks.service.PinSessionManager;
import com.metait.sharercalibrebooks.service.SyncDecisionService;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.json.JavalinJackson;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * Headless Javalin HTTP server using Java 21 virtual threads.
 * Completely decoupled from JavaFX so tests can start it on port 0 without a GUI.
 */
public final class BookHttpServer implements AutoCloseable {

    public static final int API_VERSION = 1;

    private final CatalogService catalogService;
    private final SyncDecisionService syncDecisionService;
    private final PinSessionManager pinSessionManager;
    private final String serverName;
    private final ObjectMapper objectMapper;
    private final List<Consumer<ServerEvent>> eventListeners = new CopyOnWriteArrayList<>();
    private final ReentrantLock syncClaimLock = new ReentrantLock();

    private volatile Javalin javalin;
    private volatile int boundPort = -1;
    private ScheduledExecutorService sessionWatchdog;

    public BookHttpServer(
            CatalogService catalogService,
            SyncDecisionService syncDecisionService,
            PinSessionManager pinSessionManager,
            String serverName
    ) {
        this.catalogService = catalogService;
        this.syncDecisionService = syncDecisionService;
        this.pinSessionManager = pinSessionManager;
        this.serverName = (serverName == null || serverName.isBlank()) ? "ShareCalibreBooks" : serverName;
        this.objectMapper = createObjectMapper();
    }

    public static ObjectMapper createObjectMapper() {
        return new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    public void addEventListener(Consumer<ServerEvent> listener) {
        eventListeners.add(listener);
    }

    public void removeEventListener(Consumer<ServerEvent> listener) {
        eventListeners.remove(listener);
    }

    public synchronized int start(String host, int port) {
        if (javalin != null) {
            return boundPort;
        }
        Javalin app = Javalin.create(config -> {
            config.useVirtualThreads = true;
            config.showJavalinBanner = false;
            // Disable automatic GZIP compression so binary e-book streams always match exact Content-Length & SHA-256
            config.http.disableCompression();
            config.jsonMapper(new JavalinJackson(objectMapper, false));
        });

        registerRoutes(app);
        app.exception(Exception.class, (e, ctx) -> {
            emit(ServerEvent.Type.ERROR, null, e.getMessage());
            ctx.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .json(new ErrorResponse("INTERNAL_ERROR", e.getMessage() != null ? e.getMessage() : "Server error"));
        });

        app.start(host, port);
        this.javalin = app;
        this.boundPort = app.port();
        startSessionWatchdog();
        emit(ServerEvent.Type.SERVER_STARTED, null, host + ":" + boundPort);
        return boundPort;
    }

    public synchronized int start(int port) {
        return start("0.0.0.0", port);
    }

    public synchronized void stop() {
        stopSessionWatchdog();
        if (pinSessionManager.hasActiveSession()) {
            pinSessionManager.rotatePinManually();
        }
        if (javalin != null) {
            int previousPort = boundPort;
            javalin.stop();
            javalin = null;
            boundPort = -1;
            emit(ServerEvent.Type.SERVER_STOPPED, null, "port " + previousPort);
        }
    }

    private void startSessionWatchdog() {
        stopSessionWatchdog();
        long checkIntervalMs = Math.max(100L, Math.min(5_000L, pinSessionManager.getInactivityTimeout().toMillis() / 2));
        sessionWatchdog = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "sync-inactivity-watchdog");
            t.setDaemon(true);
            return t;
        });
        sessionWatchdog.scheduleAtFixedRate(this::checkSessionInactivityTimeout, checkIntervalMs, checkIntervalMs, TimeUnit.MILLISECONDS);
    }

    private void stopSessionWatchdog() {
        if (sessionWatchdog != null) {
            sessionWatchdog.shutdownNow();
            sessionWatchdog = null;
        }
    }

    private void checkSessionInactivityTimeout() {
        try {
            pinSessionManager.expireIfTimedOut().ifPresent(expired -> {
                String reason = expired.inactivityExpired()
                        ? "Inactivity timeout (" + pinSessionManager.getInactivityTimeout().toSeconds() + "s) — transfer unlocked and PIN rotated"
                        : "Session TTL expired — transfer unlocked and PIN rotated";
                emit(ServerEvent.Type.SYNC_TIMED_OUT, expired.clientId(), reason);
                emit(ServerEvent.Type.PIN_ROTATED, expired.clientId(), "New PIN generated after timeout");
            });
        } catch (Exception ignored) {
        }
    }

    public boolean isRunning() {
        return javalin != null;
    }

    public int getPort() {
        return boundPort;
    }

    private void registerRoutes(Javalin app) {
        app.get("/api/v1/health", this::handleHealth);
        app.post("/api/v1/pin/{pin}/clients/{clientId}/sync", this::handleSync);
        app.get("/api/v1/pin/{pin}/books/{bookUid}/download", this::handleDownload);
        app.post("/api/v1/pin/{pin}/clients/{clientId}/ack", this::handleAck);
        app.post("/api/v1/pin/{pin}/clients/{clientId}/sync/complete", this::handleComplete);
    }

    private void handleHealth(Context ctx) {
        ctx.json(new HealthResponse("ok", API_VERSION, serverName, Instant.now()));
    }

    private void handleSync(Context ctx) throws IOException {
        String pin = ctx.pathParam("pin");
        String clientId = ctx.pathParam("clientId");

        if (clientId == null || clientId.isBlank()) {
            ctx.status(HttpStatus.BAD_REQUEST)
                    .json(new ErrorResponse("INVALID_CLIENT_ID", "Client ID is required."));
            return;
        }
        // Strict 1-device-at-a-time guard: serialize /sync handshakes and reject any concurrent /sync
        // while another transfer is starting or in progress before touching SyncDecisionService or share_state.db.
        if (!syncClaimLock.tryLock()) {
            emit(ServerEvent.Type.AUTH_REJECTED, clientId, "Rejected concurrent /sync while another sync handshake is running");
            ctx.status(HttpStatus.CONFLICT)
                    .json(new ErrorResponse("SYNC_IN_PROGRESS",
                            "Another transfer is currently in progress. Wait until it finishes."));
            return;
        }
        try {
            Optional<PinSessionManager.SessionSnapshot> activeSnapshot = pinSessionManager.getActiveSessionSnapshot();
            if (activeSnapshot.isPresent()) {
                emit(ServerEvent.Type.AUTH_REJECTED, clientId,
                        "Rejected /sync: transfer already in progress for device " + activeSnapshot.get().clientId());
                ctx.status(HttpStatus.CONFLICT)
                        .json(new ErrorResponse("SYNC_IN_PROGRESS",
                                "Another transfer is currently in progress. Wait until it finishes."));
                return;
            }
            if (!pinSessionManager.canClaimPin(pin)) {
                emit(ServerEvent.Type.AUTH_REJECTED, clientId, "Invalid or already used PIN on /sync");
                ctx.status(HttpStatus.UNAUTHORIZED)
                        .json(new ErrorResponse("INVALID_PIN", "Invalid or expired one-time PIN."));
                return;
            }

            SyncRequest request = parseOptionalBody(ctx, SyncRequest.class);
            SyncDecisionService.SyncPlan plan = syncDecisionService.buildSyncPlan(clientId, pin, request);

            Optional<PinSessionManager.ClaimResult> claimedOpt = pinSessionManager.claimPinForSync(
                    pin,
                    clientId,
                    plan.expectedBookUids()
            );
            if (claimedOpt.isEmpty()) {
                emit(ServerEvent.Type.AUTH_REJECTED, clientId, "Concurrent PIN claim rejected");
                ctx.status(HttpStatus.UNAUTHORIZED)
                        .json(new ErrorResponse("INVALID_PIN", "Invalid or already claimed PIN."));
                return;
            }

            PinSessionManager.ClaimResult claimed = claimedOpt.get();
            String deviceLabel = plan.client().displayLabel();
            if (!plan.targetedAsActive()) {
                emit(ServerEvent.Type.SYNC_STARTED, clientId,
                        deviceLabel + " connected (select as active device to sync books)",
                        null, null, 0, 0, null);
            } else {
                emit(ServerEvent.Type.SYNC_STARTED, clientId,
                        deviceLabel + " -> " + plan.items().size() + " to copy ("
                                + plan.alreadyDeliveredCount() + " / " + plan.totalSharedCount() + " already delivered)",
                        null, null, 0, plan.items().size(), null);
            }
            if (claimed.pinRotated()) {
                emit(ServerEvent.Type.PIN_ROTATED, clientId, "Rotated after empty sync");
            }

            ctx.json(new SyncResponse(
                    claimed.syncId(),
                    Instant.now(),
                    claimed.pinRotated(),
                    plan.totalSharedCount(),
                    plan.alreadyDeliveredCount(),
                    plan.items()
            ));
        } finally {
            syncClaimLock.unlock();
        }
    }

    private void handleDownload(Context ctx) throws IOException {
        String pin = ctx.pathParam("pin");
        String bookUid = ctx.pathParam("bookUid");

        if (!pinSessionManager.isDownloadAuthorized(pin, bookUid)) {
            emit(ServerEvent.Type.AUTH_REJECTED, null, "Unauthorized download for bookUid=" + bookUid);
            ctx.status(HttpStatus.UNAUTHORIZED)
                    .json(new ErrorResponse("INVALID_PIN", "PIN session is not valid for this download."));
            return;
        }

        Optional<BookEntry> entryOpt = catalogService.findByBookUid(bookUid);
        if (entryOpt.isEmpty()) {
            ctx.status(HttpStatus.NOT_FOUND)
                    .json(new ErrorResponse("BOOK_NOT_FOUND", "Book not found: " + bookUid));
            return;
        }

        BookEntry entry = entryOpt.get();
        Path filePath = entry.formatFile().filePath();
        if (!Files.isRegularFile(filePath) || !Files.isReadable(filePath)) {
            ctx.status(HttpStatus.NOT_FOUND)
                    .json(new ErrorResponse("FILE_MISSING", "Book file is not readable on disk."));
            return;
        }

        long fileSize = Files.size(filePath);
        ctx.contentType(entry.format().mimeType());
        ctx.header("Content-Length", Long.toString(fileSize));
        ctx.header("X-File-Sha256", entry.formatFile().sha256());

        Optional<PinSessionManager.SessionSnapshot> sessionOpt = pinSessionManager.getActiveSessionForPin(pin);
        String targetClientId = sessionOpt.map(PinSessionManager.SessionSnapshot::clientId).orElse(null);
        int ackedCount = sessionOpt.map(PinSessionManager.SessionSnapshot::ackedCount).orElse(0);
        int totalCount = sessionOpt.map(PinSessionManager.SessionSnapshot::totalExpectedCount).orElse(0);

        InputStream stream = Files.newInputStream(filePath);
        ctx.result(stream);
        emit(ServerEvent.Type.BOOK_DOWNLOADED, targetClientId,
                entry.targetFileName() + " (" + fileSize + " B)",
                bookUid, entry.targetFileName(), ackedCount, totalCount, null);
    }

    private void handleAck(Context ctx) throws IOException {
        String pin = ctx.pathParam("pin");
        String clientId = ctx.pathParam("clientId");
        AckRequest request = parseOptionalBody(ctx, AckRequest.class);
        if (request == null || request.bookUid() == null || request.bookUid().isBlank()) {
            ctx.status(HttpStatus.BAD_REQUEST)
                    .json(new ErrorResponse("INVALID_ACK", "bookUid is required."));
            return;
        }

        boolean ok = "OK".equalsIgnoreCase(request.status());
        Optional<Boolean> allAckedOpt = pinSessionManager.recordAck(
                pin,
                clientId,
                request.syncId(),
                request.bookUid(),
                ok
        );
        if (allAckedOpt.isEmpty()) {
            emit(ServerEvent.Type.AUTH_REJECTED, clientId, "Invalid PIN session on /ack");
            ctx.status(HttpStatus.UNAUTHORIZED)
                    .json(new ErrorResponse("INVALID_PIN", "PIN session is not valid for this acknowledgement."));
            return;
        }

        boolean recorded = syncDecisionService.recordDeliveryAck(
                clientId,
                request.bookUid(),
                request.sha256(),
                ok,
                allAckedOpt.get()
        );
        Optional<PinSessionManager.SessionSnapshot> sessionOpt = pinSessionManager.getActiveSessionForPin(pin);
        int ackedCount = sessionOpt.map(PinSessionManager.SessionSnapshot::ackedCount).orElse(0);
        int totalCount = sessionOpt.map(PinSessionManager.SessionSnapshot::totalExpectedCount).orElse(0);
        String fileName = catalogService.findByBookUid(request.bookUid())
                .map(BookEntry::targetFileName)
                .orElse(request.bookUid());
        emit(ServerEvent.Type.BOOK_ACKED, clientId,
                fileName + " [" + (ok ? "OK" : "FAILED") + "]",
                request.bookUid(), fileName, ackedCount, totalCount, ok);
        ctx.json(new AckResponse(recorded, request.bookUid()));
    }

    private void handleComplete(Context ctx) throws IOException {
        String pin = ctx.pathParam("pin");
        String clientId = ctx.pathParam("clientId");
        CompleteSyncRequest request = parseOptionalBody(ctx, CompleteSyncRequest.class);
        String syncId = request != null ? request.syncId() : null;

        Optional<PinSessionManager.SessionSnapshot> beforeComplete = pinSessionManager.getActiveSessionForPin(pin);
        int ackedCount = beforeComplete.map(PinSessionManager.SessionSnapshot::ackedCount).orElse(0);
        int totalCount = beforeComplete.map(PinSessionManager.SessionSnapshot::totalExpectedCount).orElse(0);

        boolean completed = pinSessionManager.completeSessionAndRotate(pin, clientId, syncId);
        if (!completed) {
            emit(ServerEvent.Type.AUTH_REJECTED, clientId, "Invalid PIN session on /sync/complete");
            ctx.status(HttpStatus.UNAUTHORIZED)
                    .json(new ErrorResponse("INVALID_PIN", "PIN session is not valid or already completed."));
            return;
        }

        emit(ServerEvent.Type.SYNC_COMPLETED, clientId, "Session complete, PIN rotated",
                null, null, ackedCount, totalCount, true);
        emit(ServerEvent.Type.PIN_ROTATED, clientId, "New PIN generated");
        ctx.json(new CompleteSyncResponse(true, true));
    }

    private <T> T parseOptionalBody(Context ctx, Class<T> type) throws IOException {
        String body = ctx.body();
        if (body == null || body.isBlank()) {
            return null;
        }
        return objectMapper.readValue(body, type);
    }

    private void emit(ServerEvent.Type type, String clientId, String details) {
        emit(type, clientId, details, null, null, 0, 0, null);
    }

    private void emit(
            ServerEvent.Type type,
            String clientId,
            String details,
            String bookUid,
            String fileName,
            int completedCount,
            int totalCount,
            Boolean ok
    ) {
        ServerEvent event = new ServerEvent(
                Instant.now(),
                type,
                clientId,
                details,
                bookUid,
                fileName,
                completedCount,
                totalCount,
                ok
        );
        for (Consumer<ServerEvent> listener : eventListeners) {
            try {
                listener.accept(event);
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void close() {
        stop();
    }
}
