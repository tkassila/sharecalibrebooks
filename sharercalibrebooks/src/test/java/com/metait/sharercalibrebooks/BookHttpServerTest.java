package com.metait.sharercalibrebooks;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.metait.sharercalibrebooks.model.BookFormat;
import com.metait.sharercalibrebooks.model.api.AckRequest;
import com.metait.sharercalibrebooks.model.api.AckResponse;
import com.metait.sharercalibrebooks.model.api.CompleteSyncRequest;
import com.metait.sharercalibrebooks.model.api.CompleteSyncResponse;
import com.metait.sharercalibrebooks.model.api.HealthResponse;
import com.metait.sharercalibrebooks.model.api.SyncBookItem;
import com.metait.sharercalibrebooks.model.api.SyncRequest;
import com.metait.sharercalibrebooks.model.api.SyncResponse;
import com.metait.sharercalibrebooks.repository.CalibreReadOnlyRepository;
import com.metait.sharercalibrebooks.repository.ShareStateRepository;
import com.metait.sharercalibrebooks.server.BookHttpServer;
import com.metait.sharercalibrebooks.service.CatalogService;
import com.metait.sharercalibrebooks.service.FileHashService;
import com.metait.sharercalibrebooks.service.FilenameSanitizer;
import com.metait.sharercalibrebooks.service.PinSessionManager;
import com.metait.sharercalibrebooks.service.SyncDecisionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end headless tests for the Javalin HTTP server and Calibre sync logic.
 * Uses a temporary test Calibre library whose metadata.db is set strictly read-only.
 */
class BookHttpServerTest {

    @TempDir
    Path tempDir;

    private Path calibreDir;
    private Path metadataDb;
    private Path epubFile;
    private Path pdfFile;
    private Path mobiFile;

    private ShareStateRepository stateRepository;
    private CatalogService catalogService;
    private SyncDecisionService syncDecisionService;
    private PinSessionManager pinSessionManager;
    private BookHttpServer server;
    private HttpClient httpClient;
    private ObjectMapper mapper;

    @BeforeEach
    void setUp() throws Exception {
        calibreDir = tempDir.resolve("calibre-library");
        Files.createDirectories(calibreDir);
        metadataDb = calibreDir.resolve("metadata.db");

        // Create tiny test book files in Calibre's Author/Title (id) folder structure:
        // Book 1 has EPUB + PDF -> PDF wins; Book 2 has MOBI only -> MOBI; Book 3 has EPUB + MOBI -> EPUB wins
        Path book1Dir = calibreDir.resolve("Mika Waltari/Sinuhe egyptiläinen (1)");
        Path book2Dir = calibreDir.resolve("Väinö Linna/Täällä Pohjantähden alla (2)");
        Path book3Dir = calibreDir.resolve("Aleksis Kivi/Seitsemän veljestä (3)");
        Files.createDirectories(book1Dir);
        Files.createDirectories(book2Dir);
        Files.createDirectories(book3Dir);

        Path book1Epub = book1Dir.resolve("Sinuhe egyptilainen - Mika Waltari.epub");
        pdfFile = book1Dir.resolve("Sinuhe egyptilainen - Mika Waltari.pdf");
        mobiFile = book2Dir.resolve("Taalla Pohjantahden alla - Vaino Linna.mobi");
        epubFile = book3Dir.resolve("Seitseman veljesta - Aleksis Kivi.epub");
        Path book3Mobi = book3Dir.resolve("Seitseman veljesta - Aleksis Kivi.mobi");

        Files.writeString(book1Epub, "EPUB-IGNORED-WHEN-PDF-EXISTS", StandardCharsets.UTF_8);
        Files.writeString(pdfFile, "%PDF-1.4 TEST-PDF-CONTENT", StandardCharsets.UTF_8);
        Files.writeString(mobiFile, "MOBI-BINARY-CONTENT-V1", StandardCharsets.UTF_8);
        Files.writeString(epubFile, "EPUB-BINARY-CONTENT-V1", StandardCharsets.UTF_8);
        Files.writeString(book3Mobi, "MOBI-IGNORED-WHEN-EPUB-EXISTS", StandardCharsets.UTF_8);

        createTestCalibreDatabase(metadataDb, 1L, 2L, 3L, "2026-12-01 10:00:00+00:00");
        assertTrue(metadataDb.toFile().setReadOnly(), "metadata.db must be read-only in tests");

        stateRepository = new ShareStateRepository(tempDir.resolve("server-data/share_state.db"));
        catalogService = new CatalogService(
                new CalibreReadOnlyRepository(),
                stateRepository,
                new FileHashService()
        );
        catalogService.addLibrary("TestCalibre", calibreDir);
        syncDecisionService = new SyncDecisionService(catalogService, stateRepository);
        pinSessionManager = new PinSessionManager();
        server = new BookHttpServer(catalogService, syncDecisionService, pinSessionManager, "TestServer");
        server.start("127.0.0.1", 0);

        httpClient = HttpClient.newHttpClient();
        mapper = BookHttpServer.createObjectMapper();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
        if (stateRepository != null) {
            stateRepository.close();
        }
        // Make metadata.db writable again so JUnit @TempDir cleanup succeeds on all platforms
        if (metadataDb != null && Files.exists(metadataDb)) {
            metadataDb.toFile().setWritable(true);
        }
    }

    @Test
    void healthEndpointRespondsWithoutPin() throws Exception {
        HttpResponse<String> response = httpClient.send(
                HttpRequest.newBuilder(uri("/api/v1/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, response.statusCode());
        HealthResponse health = mapper.readValue(response.body(), HealthResponse.class);
        assertEquals("ok", health.status());
        assertEquals(1, health.apiVersion());
        assertEquals("TestServer", health.serverName());
    }

    @Test
    void fullSyncDownloadAckCompleteRotatesPinAndSubsequentSyncIsEmpty() throws Exception {
        String dbHashBefore = FileHashService.computeSha256(metadataDb);
        String clientId = "android-device-uuid-001";

        // Wrong PIN must be rejected
        HttpResponse<String> badPinRes = postJson("/api/v1/pin/000000/clients/" + clientId + "/sync",
                new SyncRequest("Pixel Tablet", "1.0.0", null, List.of()));
        assertEquals(401, badPinRes.statusCode());

        // Phase 1: Sync with valid server-generated PIN
        String pin1 = pinSessionManager.getCurrentPin();
        HttpResponse<String> syncRes = postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync",
                new SyncRequest("Pixel Tablet", "1.0.0", null, List.of()));
        assertEquals(200, syncRes.statusCode());
        SyncResponse syncBody = mapper.readValue(syncRes.body(), SyncResponse.class);
        assertEquals(3, syncBody.items().size());
        assertFalse(syncBody.pinRotated());

        // Reusing the claimed PIN for a second /sync while transfer is active must be rejected with 409 Conflict
        HttpResponse<String> replaySyncRes = postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync",
                new SyncRequest("Another Device", "1.0.0", null, List.of()));
        assertEquals(409, replaySyncRes.statusCode());

        // Phase 2: Stream each file, verify SHA-256, and send ACK
        for (SyncBookItem item : syncBody.items()) {
            assertTrue(item.downloadPath().startsWith("/api/v1/pin/" + pin1 + "/books/"));
            HttpResponse<byte[]> fileRes = httpClient.send(
                    HttpRequest.newBuilder(uri(item.downloadPath())).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray()
            );
            assertEquals(200, fileRes.statusCode());
            String actualSha = sha256(fileRes.body());
            assertEquals(item.sha256(), actualSha);
            assertEquals(item.sha256(), fileRes.headers().firstValue("X-File-Sha256").orElse(""));

            HttpResponse<String> ackRes = postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/ack",
                    new AckRequest(syncBody.syncId(), item.bookUid(), item.format(), actualSha, "OK", null));
            assertEquals(200, ackRes.statusCode());
            AckResponse ackBody = mapper.readValue(ackRes.body(), AckResponse.class);
            assertTrue(ackBody.recorded());
        }

        // Complete session -> burns pin1 and rotates to pin2
        HttpResponse<String> completeRes = postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync/complete",
                new CompleteSyncRequest(syncBody.syncId()));
        assertEquals(200, completeRes.statusCode());
        CompleteSyncResponse completeBody = mapper.readValue(completeRes.body(), CompleteSyncResponse.class);
        assertTrue(completeBody.completed());
        assertTrue(completeBody.pinRotated());

        String pin2 = pinSessionManager.getCurrentPin();
        assertNotEquals(pin1, pin2);

        // Old PIN must no longer work
        HttpResponse<String> oldPinRes = postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync",
                new SyncRequest("Pixel Tablet", "1.0.0", Instant.now(), List.of()));
        assertEquals(401, oldPinRes.statusCode());

        // Next sync with new PIN returns empty list AND rotates PIN immediately
        HttpResponse<String> secondSyncRes = postJson("/api/v1/pin/" + pin2 + "/clients/" + clientId + "/sync",
                new SyncRequest("Pixel Tablet", "1.0.0", Instant.now(), List.of()));
        assertEquals(200, secondSyncRes.statusCode());
        SyncResponse secondSync = mapper.readValue(secondSyncRes.body(), SyncResponse.class);
        assertTrue(secondSync.items().isEmpty());
        assertTrue(secondSync.pinRotated());
        assertNotEquals(pin2, pinSessionManager.getCurrentPin());

        // Confirm metadata.db was never modified
        assertEquals(dbHashBefore, FileHashService.computeSha256(metadataDb));
    }

    @Test
    void detectsModifiedBookForcedFullSyncAndCalibreIdFallback() throws Exception {
        String clientId = "android-device-uuid-002";

        // Initial full sync
        String pin1 = pinSessionManager.getCurrentPin();
        SyncResponse sync1 = mapper.readValue(
                postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync",
                        new SyncRequest("Galaxy Tab", "1.0.0", null, List.of())).body(),
                SyncResponse.class
        );
        assertEquals(3, sync1.items().size());
        for (SyncBookItem item : sync1.items()) {
            postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/ack",
                    new AckRequest(sync1.syncId(), item.bookUid(), item.format(), item.sha256(), "OK", null));
        }
        postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync/complete",
                new CompleteSyncRequest(sync1.syncId()));

        // Simulate Calibre re-importing books with DIFFERENT calibre IDs (101, 202, 303) while content stays identical
        assertTrue(metadataDb.toFile().setWritable(true));
        Files.delete(metadataDb);
        createTestCalibreDatabase(metadataDb, 101L, 202L, 303L, "2026-12-02 12:00:00+00:00");
        assertTrue(metadataDb.toFile().setReadOnly());

        String pin2 = pinSessionManager.getCurrentPin();
        SyncResponse fallbackSync = mapper.readValue(
                postJson("/api/v1/pin/" + pin2 + "/clients/" + clientId + "/sync",
                        new SyncRequest("Galaxy Tab", "1.0.0", Instant.now(), List.of())).body(),
                SyncResponse.class
        );
        // Fallback title+format / sha256 matching prevents redundant re-download
        assertTrue(fallbackSync.items().isEmpty(), "Books with changed Calibre IDs but same bytes should not re-download");

        // Now modify one EPUB file on disk -> only that book should be offered as UPDATED
        Files.writeString(epubFile, "EPUB-BINARY-CONTENT-V2-UPDATED", StandardCharsets.UTF_8);

        String pin3 = pinSessionManager.getCurrentPin();
        SyncResponse updatedSync = mapper.readValue(
                postJson("/api/v1/pin/" + pin3 + "/clients/" + clientId + "/sync",
                        new SyncRequest("Galaxy Tab", "1.0.0", Instant.now(), List.of())).body(),
                SyncResponse.class
        );
        assertEquals(1, updatedSync.items().size());
        assertEquals("UPDATED", updatedSync.items().get(0).reason());
        assertEquals("epub", updatedSync.items().get(0).format());
        postJson("/api/v1/pin/" + pin3 + "/clients/" + clientId + "/ack",
                new AckRequest(updatedSync.syncId(), updatedSync.items().get(0).bookUid(), "epub",
                        updatedSync.items().get(0).sha256(), "OK", null));
        postJson("/api/v1/pin/" + pin3 + "/clients/" + clientId + "/sync/complete",
                new CompleteSyncRequest(updatedSync.syncId()));

        // Now server user requests forceFullSync -> all 3 books are offered with FORCE_ALL
        syncDecisionService.setForceFullSync(clientId, true);
        String pin4 = pinSessionManager.getCurrentPin();
        SyncResponse forcedSync = mapper.readValue(
                postJson("/api/v1/pin/" + pin4 + "/clients/" + clientId + "/sync",
                        new SyncRequest("Galaxy Tab", "1.0.0", Instant.now(), List.of())).body(),
                SyncResponse.class
        );
        assertEquals(3, forcedSync.items().size());
        assertTrue(forcedSync.items().stream().allMatch(i -> "FORCE_ALL".equals(i.reason())));
    }

    @Test
    void sessionClientsTrackPinConnectedDevicesTargetActiveDeviceAndQueueSingleBook() throws Exception {
        // Pre-populate a historical client in DB: it must NOT appear in session list until it connects with a PIN
        stateRepository.upsertClient("historical-old-device", "Old Tablet", Instant.now().minusSeconds(3600));
        assertTrue(syncDecisionService.listSessionClients().isEmpty());

        String deviceA = "session-device-A";
        String deviceB = "session-device-B";

        // 1) Device A connects with valid PIN -> joins session list and auto-becomes active target
        String pin1 = pinSessionManager.getCurrentPin();
        SyncResponse syncA1 = mapper.readValue(
                postJson("/api/v1/pin/" + pin1 + "/clients/" + deviceA + "/sync",
                        new SyncRequest("Tablet A", "1.0.0", null, List.of())).body(),
                SyncResponse.class
        );
        assertEquals(3, syncA1.items().size());
        assertEquals(1, syncDecisionService.listSessionClients().size());
        assertEquals(deviceA, syncDecisionService.getActiveClientId());
        for (SyncBookItem item : syncA1.items()) {
            postJson("/api/v1/pin/" + pin1 + "/clients/" + deviceA + "/ack",
                    new AckRequest(syncA1.syncId(), item.bookUid(), item.format(), item.sha256(), "OK", null));
        }
        postJson("/api/v1/pin/" + pin1 + "/clients/" + deviceA + "/sync/complete",
                new CompleteSyncRequest(syncA1.syncId()));

        // 2) Device B connects with valid PIN while Device A is still selected as active:
        //    Device B is added to session list, but receives 0 books until selected as active target.
        String pin2 = pinSessionManager.getCurrentPin();
        SyncResponse syncB1 = mapper.readValue(
                postJson("/api/v1/pin/" + pin2 + "/clients/" + deviceB + "/sync",
                        new SyncRequest("Phone B", "1.0.0", null, List.of())).body(),
                SyncResponse.class
        );
        assertTrue(syncB1.items().isEmpty());
        assertTrue(syncB1.pinRotated());
        assertEquals(2, syncDecisionService.listSessionClients().size());
        assertEquals(deviceA, syncDecisionService.getActiveClientId());

        // 3) User switches active target to Device B -> same book selection applies, Device B receives all 3 books
        syncDecisionService.setActiveClientId(deviceB);
        String pin3 = pinSessionManager.getCurrentPin();
        SyncResponse syncB2 = mapper.readValue(
                postJson("/api/v1/pin/" + pin3 + "/clients/" + deviceB + "/sync",
                        new SyncRequest("Phone B", "1.0.0", null, List.of())).body(),
                SyncResponse.class
        );
        assertEquals(3, syncB2.items().size());
        for (SyncBookItem item : syncB2.items()) {
            postJson("/api/v1/pin/" + pin3 + "/clients/" + deviceB + "/ack",
                    new AckRequest(syncB2.syncId(), item.bookUid(), item.format(), item.sha256(), "OK", null));
        }
        postJson("/api/v1/pin/" + pin3 + "/clients/" + deviceB + "/sync/complete",
                new CompleteSyncRequest(syncB2.syncId()));

        // 4) Switch active target back to Device A and queue 1 specific book ("Jaa valittu kirja tälle laitteelle")
        syncDecisionService.setActiveClientId(deviceA);
        String targetBookUid = syncA1.items().get(0).bookUid();
        syncDecisionService.queueBookForClient(deviceA, targetBookUid);
        assertTrue(syncDecisionService.listQueuedBookUidsForClient(deviceA).contains(targetBookUid));
        assertTrue(syncDecisionService.listQueuedBookUidsForClient(deviceB).isEmpty());

        String pin4 = pinSessionManager.getCurrentPin();
        SyncResponse syncA2 = mapper.readValue(
                postJson("/api/v1/pin/" + pin4 + "/clients/" + deviceA + "/sync",
                        new SyncRequest("Tablet A", "1.0.0", Instant.now(), List.of())).body(),
                SyncResponse.class
        );
        assertEquals(1, syncA2.items().size());
        assertEquals(targetBookUid, syncA2.items().get(0).bookUid());
        assertEquals("UPDATED", syncA2.items().get(0).reason());

        postJson("/api/v1/pin/" + pin4 + "/clients/" + deviceA + "/ack",
                new AckRequest(syncA2.syncId(), targetBookUid, syncA2.items().get(0).format(),
                        syncA2.items().get(0).sha256(), "OK", null));
        postJson("/api/v1/pin/" + pin4 + "/clients/" + deviceA + "/sync/complete",
                new CompleteSyncRequest(syncA2.syncId()));

        // Queue for Device A is cleared after ACK
        assertTrue(syncDecisionService.listQueuedBookUidsForClient(deviceA).isEmpty());
    }

    @Test
    void streamsLargeFileUncompressedEvenWithAcceptEncodingGzipAndResumesAfterInterruption() throws Exception {
        // Write a 64 KiB repetitive payload (well above Javalin's 1500-byte GZIP threshold)
        byte[] largePayload = "CALIBRE-EPUB-BLOCK-0123456789ABCDEF\n".repeat(2000).getBytes(StandardCharsets.UTF_8);
        Files.write(epubFile, largePayload);

        String clientId = "android-resume-device";
        String pin1 = pinSessionManager.getCurrentPin();
        SyncResponse sync1 = mapper.readValue(
                postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync",
                        new SyncRequest("ResumePhone", "1.0.0", null, List.of())).body(),
                SyncResponse.class
        );
        assertEquals(3, sync1.totalSharedCount());
        assertEquals(0, sync1.alreadyDeliveredCount());
        assertEquals(3, sync1.items().size());

        // Download ONLY the first (large EPUB) item while explicitly sending Accept-Encoding: gzip (like Dart http)
        SyncBookItem epubItem = sync1.items().stream()
                .filter(i -> "epub".equals(i.format()))
                .findFirst()
                .orElseThrow();

        HttpResponse<byte[]> downloadRes = httpClient.send(
                HttpRequest.newBuilder(uri(epubItem.downloadPath()))
                        .header("Accept-Encoding", "gzip")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofByteArray()
        );
        assertEquals(200, downloadRes.statusCode());
        assertTrue(downloadRes.headers().firstValue("Content-Encoding").isEmpty(),
                "Binary e-book download must not be gzip-compressed");
        assertEquals(largePayload.length, downloadRes.body().length);
        assertEquals(Long.toString(largePayload.length),
                downloadRes.headers().firstValue("Content-Length").orElse(""));
        assertEquals(epubItem.sha256(), sha256(downloadRes.body()));

        // ACK the first book, then simulate abrupt interruption (client killed before /sync/complete)
        HttpResponse<String> ackRes = postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/ack",
                new AckRequest(sync1.syncId(), epubItem.bookUid(), epubItem.format(), epubItem.sha256(), "OK", null));
        assertEquals(200, ackRes.statusCode());

        // Next session with fresh PIN must resume with ONLY the 2 remaining books (1 already delivered)
        String pin2 = pinSessionManager.rotatePinManually();
        SyncResponse sync2 = mapper.readValue(
                postJson("/api/v1/pin/" + pin2 + "/clients/" + clientId + "/sync",
                        new SyncRequest("ResumePhone", "1.0.0", Instant.now(), List.of())).body(),
                SyncResponse.class
        );
        assertEquals(3, sync2.totalSharedCount());
        assertEquals(1, sync2.alreadyDeliveredCount());
        assertEquals(2, sync2.items().size());
        assertTrue(sync2.items().stream().noneMatch(i -> i.bookUid().equals(epubItem.bookUid())));
    }

    @Test
    void multipleBooksWithIdenticalTitleAndFormatGetUniqueUidsAndMatchingChecksums() throws Exception {
        // Add 3 distinct PDF books all sharing the exact same title "Unknown" (common in real Calibre libraries)
        assertTrue(metadataDb.toFile().setWritable(true));
        Path u1Dir = calibreDir.resolve("Unknown/Unknown (301)");
        Path u2Dir = calibreDir.resolve("Unknown/Unknown (302)");
        Path u3Dir = calibreDir.resolve("Unknown/Unknown (303)");
        Files.createDirectories(u1Dir);
        Files.createDirectories(u2Dir);
        Files.createDirectories(u3Dir);

        Files.writeString(u1Dir.resolve("doc1.pdf"), "%PDF-1.4 FIRST-UNKNOWN-BOOK-PAYLOAD", StandardCharsets.UTF_8);
        Files.writeString(u2Dir.resolve("doc2.pdf"), "%PDF-1.4 SECOND-UNKNOWN-BOOK-PAYLOAD", StandardCharsets.UTF_8);
        Files.writeString(u3Dir.resolve("doc3.pdf"), "%PDF-1.4 THIRD-UNKNOWN-BOOK-PAYLOAD", StandardCharsets.UTF_8);

        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + metadataDb.toAbsolutePath());
             Statement st = conn.createStatement()) {
            st.execute("INSERT INTO authors VALUES (99, 'Unknown');");
            st.execute("INSERT INTO books VALUES (301, 'Unknown', 'Unknown/Unknown (301)', NULL, '2026-12-03 10:00:00+00:00');");
            st.execute("INSERT INTO books VALUES (302, 'Unknown', 'Unknown/Unknown (302)', NULL, '2026-12-03 10:00:00+00:00');");
            st.execute("INSERT INTO books VALUES (303, 'Unknown', 'Unknown/Unknown (303)', NULL, '2026-12-03 10:00:00+00:00');");
            st.execute("INSERT INTO books_authors_link VALUES (301, 301, 99), (302, 302, 99), (303, 303, 99);");
            st.execute("INSERT INTO data VALUES (301, 301, 'PDF', 35, 'doc1');");
            st.execute("INSERT INTO data VALUES (302, 302, 'PDF', 36, 'doc2');");
            st.execute("INSERT INTO data VALUES (303, 303, 'PDF', 35, 'doc3');");
        }
        assertTrue(metadataDb.toFile().setReadOnly());

        String clientId = "android-duplicate-title-device";
        String pin1 = pinSessionManager.getCurrentPin();
        SyncResponse sync1 = mapper.readValue(
                postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync",
                        new SyncRequest("DupPhone", "1.0.0", null, List.of())).body(),
                SyncResponse.class
        );
        // 3 original books + 3 "Unknown" PDFs = 6 total items, all with distinct bookUids & targetFileNames
        assertEquals(6, sync1.items().size());
        Set<String> uids = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (SyncBookItem item : sync1.items()) {
            assertTrue(uids.add(item.bookUid()), "Duplicate bookUid detected: " + item.bookUid());
            assertTrue(names.add(item.targetFileName()), "Duplicate targetFileName: " + item.targetFileName());

            HttpResponse<byte[]> dl = httpClient.send(
                    HttpRequest.newBuilder(uri(item.downloadPath())).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray()
            );
            assertEquals(200, dl.statusCode());
            assertEquals(item.sha256(), sha256(dl.body()),
                    "Downloaded bytes SHA-256 must match manifest item for " + item.targetFileName());

            HttpResponse<String> ack = postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/ack",
                    new AckRequest(sync1.syncId(), item.bookUid(), item.format(), item.sha256(), "OK", null));
            assertEquals(200, ack.statusCode());
        }
        postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync/complete",
                new CompleteSyncRequest(sync1.syncId()));

        // Next sync must report all 6 already delivered and 0 remaining
        String pin2 = pinSessionManager.getCurrentPin();
        SyncResponse sync2 = mapper.readValue(
                postJson("/api/v1/pin/" + pin2 + "/clients/" + clientId + "/sync",
                        new SyncRequest("DupPhone", "1.0.0", Instant.now(), List.of())).body(),
                SyncResponse.class
        );
        assertEquals(6, sync2.totalSharedCount());
        assertEquals(6, sync2.alreadyDeliveredCount());
        assertTrue(sync2.items().isEmpty());
    }

    @Test
    void detectsMetadataOnlyChangeWithoutRequiringBinaryRedownload() throws Exception {
        // Add rich optional Calibre metadata tables (comments, publishers, languages, identifiers, ratings)
        assertTrue(metadataDb.toFile().setWritable(true));
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + metadataDb.toAbsolutePath());
             Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE comments (id INTEGER PRIMARY KEY, book INTEGER, text TEXT);");
            st.execute("CREATE TABLE publishers (id INTEGER PRIMARY KEY, name TEXT);");
            st.execute("CREATE TABLE books_publishers_link (id INTEGER PRIMARY KEY, book INTEGER, publisher INTEGER);");
            st.execute("CREATE TABLE languages (id INTEGER PRIMARY KEY, lang_code TEXT);");
            st.execute("CREATE TABLE books_languages_link (id INTEGER PRIMARY KEY, book INTEGER, lang_code INTEGER, item_order INTEGER);");
            st.execute("CREATE TABLE identifiers (id INTEGER PRIMARY KEY, book INTEGER, type TEXT, val TEXT);");
            st.execute("CREATE TABLE ratings (id INTEGER PRIMARY KEY, rating INTEGER);");
            st.execute("CREATE TABLE books_ratings_link (id INTEGER PRIMARY KEY, book INTEGER, rating INTEGER);");

            st.execute("INSERT INTO comments VALUES (1, 1, 'Alkuperäinen kuvaus');");
            st.execute("INSERT INTO publishers VALUES (1, 'WSOY');");
            st.execute("INSERT INTO books_publishers_link VALUES (1, 1, 1);");
            st.execute("INSERT INTO languages VALUES (1, 'fin');");
            st.execute("INSERT INTO books_languages_link VALUES (1, 1, 1, 0);");
            st.execute("INSERT INTO identifiers VALUES (1, 1, 'isbn', '9789510345678');");
            st.execute("INSERT INTO ratings VALUES (1, 10);");
            st.execute("INSERT INTO books_ratings_link VALUES (1, 1, 1);");
        }
        assertTrue(metadataDb.toFile().setReadOnly());

        String clientId = "android-metadata-device";
        String pin1 = pinSessionManager.getCurrentPin();
        SyncResponse sync1 = mapper.readValue(
                postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync",
                        new SyncRequest("MetaPhone", "1.0.0", null, List.of())).body(),
                SyncResponse.class
        );
        SyncBookItem sinuhe = sync1.items().stream()
                .filter(i -> i.calibreId() == 1L)
                .findFirst()
                .orElseThrow();
        assertEquals("Alkuperäinen kuvaus", sinuhe.description());
        assertEquals("WSOY", sinuhe.publisher());
        assertEquals(List.of("fin"), sinuhe.languages());
        assertEquals("9789510345678", sinuhe.identifiers().get("isbn"));
        assertEquals(5.0, sinuhe.rating());

        for (SyncBookItem item : sync1.items()) {
            postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/ack",
                    new AckRequest(sync1.syncId(), item.bookUid(), item.format(), item.sha256(),
                            item.metadataSha256(), "OK", null));
        }
        postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync/complete",
                new CompleteSyncRequest(sync1.syncId()));

        // Now modify ONLY the description in Calibre metadata.db (book file bytes stay untouched)
        assertTrue(metadataDb.toFile().setWritable(true));
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + metadataDb.toAbsolutePath());
             Statement st = conn.createStatement()) {
            st.execute("UPDATE comments SET text = 'Korjattu ja täydennetty kuvaus' WHERE book = 1;");
        }
        assertTrue(metadataDb.toFile().setReadOnly());

        String pin2 = pinSessionManager.getCurrentPin();
        SyncResponse sync2 = mapper.readValue(
                postJson("/api/v1/pin/" + pin2 + "/clients/" + clientId + "/sync",
                        new SyncRequest("MetaPhone", "1.0.0", Instant.now(), List.of())).body(),
                SyncResponse.class
        );
        assertEquals(1, sync2.items().size());
        SyncBookItem updatedMeta = sync2.items().get(0);
        assertEquals("METADATA_UPDATED", updatedMeta.reason());
        assertEquals("Korjattu ja täydennetty kuvaus", updatedMeta.description());
        assertNotEquals(sinuhe.metadataSha256(), updatedMeta.metadataSha256());

        // Client ACKs metadata update without needing to download the PDF again
        postJson("/api/v1/pin/" + pin2 + "/clients/" + clientId + "/ack",
                new AckRequest(sync2.syncId(), updatedMeta.bookUid(), updatedMeta.format(),
                        updatedMeta.sha256(), updatedMeta.metadataSha256(), "OK", null));
        postJson("/api/v1/pin/" + pin2 + "/clients/" + clientId + "/sync/complete",
                new CompleteSyncRequest(sync2.syncId()));

        String pin3 = pinSessionManager.getCurrentPin();
        SyncResponse sync3 = mapper.readValue(
                postJson("/api/v1/pin/" + pin3 + "/clients/" + clientId + "/sync",
                        new SyncRequest("MetaPhone", "1.0.0", Instant.now(), List.of())).body(),
                SyncResponse.class
        );
        assertTrue(sync3.items().isEmpty());
    }

    @Test
    void redownloadsBooksMissingFromClientBooksFolderEvenWhenAlreadyDelivered() throws Exception {
        String clientId = "android-deleted-books-device";

        // 1) Initial full sync and ACK all 3 books
        String pin1 = pinSessionManager.getCurrentPin();
        SyncResponse sync1 = mapper.readValue(
                postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync",
                        new SyncRequest("ReaderPhone", "1.0.0", null, List.of(), true, List.of())).body(),
                SyncResponse.class
        );
        assertEquals(3, sync1.items().size());
        for (SyncBookItem item : sync1.items()) {
            postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/ack",
                    new AckRequest(sync1.syncId(), item.bookUid(), item.format(), item.sha256(),
                            item.metadataSha256(), "OK", null));
        }
        postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync/complete",
                new CompleteSyncRequest(sync1.syncId()));

        // 2) Simulate user deleting 2 books in their e-book reader app (only 1 remains in /Books)
        String keptFileName = sync1.items().get(0).targetFileName();
        String pin2 = pinSessionManager.getCurrentPin();
        SyncResponse sync2 = mapper.readValue(
                postJson("/api/v1/pin/" + pin2 + "/clients/" + clientId + "/sync",
                        new SyncRequest("ReaderPhone", "1.0.0", Instant.now(), List.of(),
                                true, List.of(keptFileName))).body(),
                SyncResponse.class
        );
        assertEquals(3, sync2.totalSharedCount());
        assertEquals(1, sync2.alreadyDeliveredCount());
        assertEquals(2, sync2.items().size());
        assertTrue(sync2.items().stream().noneMatch(i -> i.targetFileName().equals(keptFileName)));
        assertTrue(sync2.items().stream().noneMatch(i -> "METADATA_UPDATED".equals(i.reason())),
                "Missing files must be sent for full binary download, never METADATA_UPDATED");
        postJson("/api/v1/pin/" + pin2 + "/clients/" + clientId + "/sync/complete",
                new CompleteSyncRequest(sync2.syncId()));

        // 3) Simulate user clearing ALL books from /Books -> all 3 books must be offered for full download
        String pin3 = pinSessionManager.getCurrentPin();
        SyncResponse sync3 = mapper.readValue(
                postJson("/api/v1/pin/" + pin3 + "/clients/" + clientId + "/sync",
                        new SyncRequest("ReaderPhone", "1.0.0", Instant.now(), List.of(),
                                true, List.of())).body(),
                SyncResponse.class
        );
        assertEquals(3, sync3.items().size());
        assertEquals(0, sync3.alreadyDeliveredCount());
        assertTrue(sync3.items().stream().noneMatch(i -> "METADATA_UPDATED".equals(i.reason())));
    }

    @Test
    void manualPinRotationDisconnectsInFlightSessionAndClearsSessionDevices() throws Exception {
        String clientId = "android-disconnect-device";
        String pin1 = pinSessionManager.getCurrentPin();
        SyncResponse sync1 = mapper.readValue(
                postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync",
                        new SyncRequest("ActiveTablet", "1.0.0", null, List.of())).body(),
                SyncResponse.class
        );
        assertEquals(3, sync1.items().size());
        assertEquals(1, syncDecisionService.listSessionClients().size());
        assertEquals(clientId, syncDecisionService.getActiveClientId());

        // Simulate clicking "Uusi PIN" / "New PIN": rotate PIN and clear session device list
        String pin2 = pinSessionManager.rotatePinManually();
        syncDecisionService.clearSessionClients();

        assertNotEquals(pin1, pin2);
        assertTrue(syncDecisionService.listSessionClients().isEmpty());
        assertEquals(null, syncDecisionService.getActiveClientId());

        // In-flight client using old PIN must immediately receive 401 on download and ack
        SyncBookItem firstItem = sync1.items().get(0);
        HttpResponse<byte[]> dlRes = httpClient.send(
                HttpRequest.newBuilder(uri(firstItem.downloadPath())).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray()
        );
        assertEquals(401, dlRes.statusCode());

        HttpResponse<String> ackRes = postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/ack",
                new AckRequest(sync1.syncId(), firstItem.bookUid(), firstItem.format(), firstItem.sha256(), "OK", null));
        assertEquals(401, ackRes.statusCode());
    }

    @Test
    void persistsDeviceModelEmitsLiveDownloadEventsAndDeletesOfflineHistoricalDevice() throws Exception {
        List<com.metait.sharercalibrebooks.server.ServerEvent> capturedEvents =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        server.addEventListener(capturedEvents::add);

        String clientId = "android-model-test-1";
        String pin = pinSessionManager.getCurrentPin();
        SyncResponse sync = mapper.readValue(
                postJson("/api/v1/pin/" + pin + "/clients/" + clientId + "/sync",
                        new SyncRequest(
                                "Timo's Galaxy",
                                "Samsung SM-S918B (Android 14)",
                                "1.0.0",
                                null,
                                List.of(),
                                true,
                                List.of()
                        )).body(),
                SyncResponse.class
        );
        assertEquals(3, sync.items().size());

        // Verify deviceModel persisted and formatted on ClientDevice
        var storedClient = syncDecisionService.findClient(clientId).orElseThrow();
        assertEquals("Timo's Galaxy", storedClient.deviceName());
        assertEquals("Samsung SM-S918B (Android 14)", storedClient.deviceModel());
        assertEquals("Timo's Galaxy (Samsung SM-S918B (Android 14))", storedClient.displayLabel());

        // Download and ACK first book and check live ServerEvent metadata
        SyncBookItem first = sync.items().get(0);
        HttpResponse<byte[]> dl = httpClient.send(
                HttpRequest.newBuilder(uri(first.downloadPath())).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray()
        );
        assertEquals(200, dl.statusCode());

        var dlEvent = capturedEvents.stream()
                .filter(e -> e.type() == com.metait.sharercalibrebooks.server.ServerEvent.Type.BOOK_DOWNLOADED)
                .findFirst()
                .orElseThrow();
        assertEquals(clientId, dlEvent.clientId());
        assertEquals(first.bookUid(), dlEvent.bookUid());
        assertEquals(first.targetFileName(), dlEvent.fileName());
        assertEquals(3, dlEvent.totalCount());

        postJson("/api/v1/pin/" + pin + "/clients/" + clientId + "/ack",
                new AckRequest(sync.syncId(), first.bookUid(), first.format(), first.sha256(), "OK", null));
        postJson("/api/v1/pin/" + pin + "/clients/" + clientId + "/sync/complete",
                new CompleteSyncRequest(sync.syncId()));

        assertEquals(1, syncDecisionService.countDeliveriesByClientId().getOrDefault(clientId, 0));

        // While still in session, deletion must be refused
        assertTrue(syncDecisionService.isClientConnectedInSession(clientId));
        assertTrue(!syncDecisionService.deleteHistoricalClient(clientId));

        // After disconnecting session clients, historical offline client can be deleted with cascading records
        syncDecisionService.clearSessionClients();
        assertTrue(syncDecisionService.deleteHistoricalClient(clientId));
        assertTrue(syncDecisionService.findClient(clientId).isEmpty());
        assertTrue(syncDecisionService.listDeliveriesForClient(clientId).isEmpty());
    }

    @Test
    void forceFullSyncTriggeredMidTransferIsPreservedByOptimisticLocking() throws Exception {
        String clientId = "android-mid-force-device";
        String pin1 = pinSessionManager.getCurrentPin();
        SyncResponse sync1 = mapper.readValue(
                postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync",
                        new SyncRequest("MidForcePhone", "1.0.0", null, List.of())).body(),
                SyncResponse.class
        );
        assertEquals(3, sync1.items().size());

        // User clicks "Force Update All" in the GUI while the first transfer is still running!
        syncDecisionService.setForceFullSync(clientId, true);

        // In-flight sync finishes ACKing all 3 books and completes
        for (SyncBookItem item : sync1.items()) {
            postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/ack",
                    new AckRequest(sync1.syncId(), item.bookUid(), item.format(), item.sha256(), "OK", null));
        }
        postJson("/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync/complete",
                new CompleteSyncRequest(sync1.syncId()));

        // Optimistic lock must preserve forceFullSync=true because clients.version changed mid-sync
        assertTrue(syncDecisionService.findClient(clientId).orElseThrow().forceFullSync());
    }

    @Test
    void rejectsSecondDeviceWith409WhileTransferIsInProgress() throws Exception {
        String deviceA = "android-active-transfer-a";
        String deviceB = "android-blocked-transfer-b";
        String pin = pinSessionManager.getCurrentPin();

        // Device A starts a transfer with 3 pending books
        HttpResponse<String> syncARes = postJson("/api/v1/pin/" + pin + "/clients/" + deviceA + "/sync",
                new SyncRequest("DeviceA", "1.0.0", null, List.of()));
        assertEquals(200, syncARes.statusCode());
        assertTrue(pinSessionManager.hasActiveSession());

        // While Device A's transfer is active, Device B must be rejected with 409 Conflict
        // and must NOT be registered in sessionClients or share_state.db
        HttpResponse<String> syncBRes = postJson("/api/v1/pin/" + pin + "/clients/" + deviceB + "/sync",
                new SyncRequest("DeviceB", "1.0.0", null, List.of()));
        assertEquals(409, syncBRes.statusCode());
        assertTrue(syncBRes.body().contains("SYNC_IN_PROGRESS"));
        assertTrue(syncDecisionService.findClient(deviceB).isEmpty());
        assertEquals(1, syncDecisionService.listSessionClients().size());
    }

    @Test
    void expiresInactiveTransferAutomaticallyAndUnlocksForNextDevice() throws Exception {
        PinSessionManager shortTimeoutPins = new PinSessionManager(
                java.time.Duration.ofMinutes(30),
                java.time.Duration.ofMillis(250)
        );
        List<com.metait.sharercalibrebooks.server.ServerEvent> events =
                new java.util.concurrent.CopyOnWriteArrayList<>();

        try (BookHttpServer watchdogServer = new BookHttpServer(
                catalogService, syncDecisionService, shortTimeoutPins, "WatchdogTestServer")) {
            watchdogServer.addEventListener(events::add);
            int port = watchdogServer.start("127.0.0.1", 0);

            String clientId = "android-vanished-device";
            String pin1 = shortTimeoutPins.getCurrentPin();
            HttpResponse<String> syncRes = httpClient.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port
                                    + "/api/v1/pin/" + pin1 + "/clients/" + clientId + "/sync"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    mapper.writeValueAsString(new SyncRequest("VanishedPhone", "1.0.0", null, List.of()))))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, syncRes.statusCode());
            SyncResponse sync = mapper.readValue(syncRes.body(), SyncResponse.class);
            assertEquals(3, sync.items().size());

            // Wait 120ms and perform 1 download -> sliding inactivity timer resets, transfer stays alive
            Thread.sleep(120);
            HttpResponse<byte[]> dlRes = httpClient.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + sync.items().get(0).downloadPath()))
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofByteArray()
            );
            assertEquals(200, dlRes.statusCode());
            assertTrue(shortTimeoutPins.hasActiveSession());

            // Now go silent past 250ms -> background watchdog must automatically expire the session and rotate PIN
            long deadline = System.currentTimeMillis() + 2000;
            while (System.currentTimeMillis() < deadline
                    && events.stream().noneMatch(e -> e.type() == com.metait.sharercalibrebooks.server.ServerEvent.Type.SYNC_TIMED_OUT)) {
                Thread.sleep(40);
            }

            assertTrue(events.stream().anyMatch(
                    e -> e.type() == com.metait.sharercalibrebooks.server.ServerEvent.Type.SYNC_TIMED_OUT
                            && clientId.equals(e.clientId())),
                    "Expected SYNC_TIMED_OUT event after inactivity");
            assertTrue(!shortTimeoutPins.hasActiveSession());
            String pin2 = shortTimeoutPins.getCurrentPin();
            assertNotEquals(pin1, pin2);

            // Old PIN must now fail with 401
            HttpResponse<byte[]> staleDl = httpClient.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + sync.items().get(1).downloadPath()))
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofByteArray()
            );
            assertEquals(401, staleDl.statusCode());

            // Fresh sync with newly rotated PIN succeeds immediately
            HttpResponse<String> nextSync = httpClient.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port
                                    + "/api/v1/pin/" + pin2 + "/clients/" + clientId + "/sync"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    mapper.writeValueAsString(new SyncRequest("VanishedPhone", "1.0.0", null, List.of()))))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, nextSync.statusCode());
        }
    }

    @Test
    void sanitizesFinnishAndSpecialCharactersInTargetFileNames() {
        Set<String> used = new HashSet<>();
        String name1 = FilenameSanitizer.buildUniqueTargetFileName(
                List.of("Väinö Linna"),
                "Täällä: Pohjantähden / alla? *Osa 1*",
                10L,
                BookFormat.EPUB,
                used
        );
        assertEquals("Väinö Linna - Täällä Pohjantähden alla Osa 1.epub", name1);

        // Second identical title+author+format resolves collision cleanly
        String name2 = FilenameSanitizer.buildUniqueTargetFileName(
                List.of("Väinö Linna"),
                "Täällä: Pohjantähden / alla? *Osa 1*",
                11L,
                BookFormat.EPUB,
                used
        );
        assertEquals("Väinö Linna - Täällä Pohjantähden alla Osa 1 (11).epub", name2);
    }

    private HttpResponse<String> postJson(String path, Object payload) throws Exception {
        String json = mapper.writeValueAsString(payload);
        return httpClient.send(
                HttpRequest.newBuilder(uri(path))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + server.getPort() + path);
    }

    private static String sha256(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(md.digest(data));
    }

    private static void createTestCalibreDatabase(Path dbFile, long book1Id, long book2Id, long book3Id, String lastModified) throws Exception {
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbFile.toAbsolutePath());
             Statement st = conn.createStatement()) {
            st.execute("""
                    CREATE TABLE books (
                        id INTEGER PRIMARY KEY,
                        title TEXT NOT NULL,
                        path TEXT NOT NULL,
                        series_index REAL,
                        last_modified TEXT
                    );
                    """);
            st.execute("CREATE TABLE authors (id INTEGER PRIMARY KEY, name TEXT NOT NULL);");
            st.execute("CREATE TABLE books_authors_link (id INTEGER PRIMARY KEY, book INTEGER, author INTEGER);");
            st.execute("CREATE TABLE series (id INTEGER PRIMARY KEY, name TEXT NOT NULL);");
            st.execute("CREATE TABLE books_series_link (id INTEGER PRIMARY KEY, book INTEGER, series INTEGER);");
            st.execute("CREATE TABLE tags (id INTEGER PRIMARY KEY, name TEXT NOT NULL);");
            st.execute("CREATE TABLE books_tags_link (id INTEGER PRIMARY KEY, book INTEGER, tag INTEGER);");
            st.execute("CREATE TABLE data (id INTEGER PRIMARY KEY, book INTEGER, format TEXT, uncompressed_size INTEGER, name TEXT);");

            st.execute("INSERT INTO authors VALUES (1, 'Mika Waltari'), (2, 'Väinö Linna'), (3, 'Aleksis Kivi');");
            st.execute("INSERT INTO series VALUES (1, 'Pohjantähti');");
            st.execute("INSERT INTO tags VALUES (1, 'Klassikko');");

            st.execute("INSERT INTO books VALUES (" + book1Id + ", 'Sinuhe egyptiläinen', 'Mika Waltari/Sinuhe egyptiläinen (1)', NULL, '" + lastModified + "');");
            st.execute("INSERT INTO books VALUES (" + book2Id + ", 'Täällä Pohjantähden alla', 'Väinö Linna/Täällä Pohjantähden alla (2)', 1.0, '" + lastModified + "');");
            st.execute("INSERT INTO books VALUES (" + book3Id + ", 'Seitsemän veljestä', 'Aleksis Kivi/Seitsemän veljestä (3)', NULL, '" + lastModified + "');");

            st.execute("INSERT INTO books_authors_link VALUES (1, " + book1Id + ", 1), (2, " + book2Id + ", 2), (3, " + book3Id + ", 3);");
            st.execute("INSERT INTO books_series_link VALUES (1, " + book2Id + ", 1);");
            st.execute("INSERT INTO books_tags_link VALUES (1, " + book1Id + ", 1), (2, " + book2Id + ", 1), (3, " + book3Id + ", 1);");

            st.execute("INSERT INTO data VALUES (1, " + book1Id + ", 'EPUB', 28, 'Sinuhe egyptilainen - Mika Waltari');");
            st.execute("INSERT INTO data VALUES (2, " + book1Id + ", 'PDF', 25, 'Sinuhe egyptilainen - Mika Waltari');");
            st.execute("INSERT INTO data VALUES (3, " + book2Id + ", 'MOBI', 22, 'Taalla Pohjantahden alla - Vaino Linna');");
            st.execute("INSERT INTO data VALUES (4, " + book3Id + ", 'EPUB', 22, 'Seitseman veljesta - Aleksis Kivi');");
            st.execute("INSERT INTO data VALUES (5, " + book3Id + ", 'MOBI', 29, 'Seitseman veljesta - Aleksis Kivi');");
        }
    }
}
