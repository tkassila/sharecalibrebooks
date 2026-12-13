package com.metait.sharercalibrebooks;

import com.metait.sharercalibrebooks.model.BookFormat;
import com.metait.sharercalibrebooks.model.CalibreLibrary;
import com.metait.sharercalibrebooks.model.ClientDevice;
import com.metait.sharercalibrebooks.model.DeliveryRecord;
import com.metait.sharercalibrebooks.repository.ShareStateRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OptimisticLockingRepositoryTest {

    @TempDir
    Path tempDir;

    @Test
    void staleDeliveryUpdateNeverOverwritesNewerRow() throws Exception {
        try (ShareStateRepository repo = new ShareStateRepository(tempDir.resolve("state.db"))) {
            CalibreLibrary lib = repo.addOrUpdateLibrary("Calibre", tempDir.resolve("calibre"));
            Instant t1 = Instant.parse("2026-12-11T01:00:00Z");
            Instant t2 = Instant.parse("2026-12-11T01:05:00Z");
            Instant t0 = Instant.parse("2026-12-11T00:30:00Z");

            repo.upsertClient("dev-1", "Galaxy", "Samsung SM-S918B", t1);
            assertTrue(repo.recordDelivery(
                    "dev-1", "uid-1", lib.id(), 10L, "sinuhe", BookFormat.EPUB,
                    "Mika Waltari - Sinuhe.epub", "sha-v1", "meta-v1", 1000L, t1, t1));

            // Two threads read the same v1 snapshot
            DeliveryRecord readerA = repo.findDelivery("dev-1", "uid-1", "sinuhe", BookFormat.EPUB).orElseThrow();
            DeliveryRecord readerB = repo.findDelivery("dev-1", "uid-1", "sinuhe", BookFormat.EPUB).orElseThrow();
            assertEquals(1L, readerA.version());

            // Thread A updates first -> succeeds and increments version to 2
            assertTrue(repo.updateDeliveryIfUnchanged(
                    readerA, lib.id(), 10L, "sinuhe", BookFormat.EPUB,
                    "Mika Waltari - Sinuhe.epub", "sha-v2", "meta-v2", 2000L, t2, t2));

            // Thread B attempts stale update with v1 -> rejected without overwriting Thread A's data
            assertFalse(repo.updateDeliveryIfUnchanged(
                    readerB, lib.id(), 10L, "sinuhe", BookFormat.EPUB,
                    "Mika Waltari - Sinuhe.epub", "sha-stale", "meta-stale", 1500L, t1, t1));

            // Timestamp-guarded upsert also refuses an older sharedAt (t0 < t2)
            assertFalse(repo.recordDelivery(
                    "dev-1", "uid-1", lib.id(), 10L, "sinuhe", BookFormat.EPUB,
                    "Mika Waltari - Sinuhe.epub", "sha-older", "meta-older", 500L, t0, t0));

            DeliveryRecord latest = repo.findDelivery("dev-1", "uid-1", "sinuhe", BookFormat.EPUB).orElseThrow();
            assertEquals(2L, latest.version());
            assertEquals("sha-v2", latest.sha256());
            assertEquals("meta-v2", latest.metadataSha256());
            assertEquals(t2, latest.sharedAt());
        }
    }

    @Test
    void optimisticClientAndBookLocksProtectConcurrentChanges() throws Exception {
        try (ShareStateRepository repo = new ShareStateRepository(tempDir.resolve("state2.db"))) {
            CalibreLibrary lib = repo.addOrUpdateLibrary("Calibre", tempDir.resolve("calibre"));
            Instant t1 = Instant.parse("2026-12-11T01:00:00Z");
            Instant t0 = Instant.parse("2026-12-11T00:00:00Z");

            ClientDevice initial = repo.upsertClient("dev-1", "Phone", "Pixel 8", t1);
            assertEquals(1L, initial.version());

            // Older timestamp upsert must not overwrite newer client info
            ClientDevice afterOlder = repo.upsertClient("dev-1", "OldName", "OldModel", t0);
            assertEquals("Phone", afterOlder.deviceName());
            assertEquals(1L, afterOlder.version());

            // User sets forceFullSync mid-sync -> bumps version to 2
            repo.setForceFullSync("dev-1", true);
            ClientDevice forced = repo.findClient("dev-1").orElseThrow();
            assertTrue(forced.forceFullSync());
            assertEquals(2L, forced.version());

            // Finishing sync tries to clear forceFullSync using stale v1 -> rejected!
            assertFalse(repo.setForceFullSyncIfUnchanged("dev-1", false, initial.version()));
            assertTrue(repo.findClient("dev-1").orElseThrow().forceFullSync());

            // Clearing with fresh v2 succeeds -> version becomes 3
            assertTrue(repo.setForceFullSyncIfUnchanged("dev-1", false, forced.version()));
            ClientDevice cleared = repo.findClient("dev-1").orElseThrow();
            assertFalse(cleared.forceFullSync());
            assertEquals(3L, cleared.version());

            // Book identity optimistic update
            ShareStateRepository.BookIdentity id1 = repo.resolveOrCreateBookIdentity(
                    lib.id(), 1L, "sinuhe", "waltari", BookFormat.EPUB, "sha-1", Set.of(), Set.of(1L));
            assertEquals(1L, id1.version());
            assertTrue(repo.setBookSharedEnabledIfUnchanged(id1.bookUid(), false, 1L));
            // Stale version 1 cannot overwrite the newer shared_enabled=false
            assertFalse(repo.setBookSharedEnabledIfUnchanged(id1.bookUid(), true, 1L));
            assertFalse(repo.findBookIdentity(id1.bookUid()).orElseThrow().sharedEnabled());
            assertEquals(2L, repo.findBookIdentity(id1.bookUid()).orElseThrow().version());
        }
    }

    @Test
    void migratesLegacyDatabaseWithoutVersionOrUpdatedAtColumns() throws Exception {
        Path legacyDb = tempDir.resolve("legacy_state.db");
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + legacyDb.toAbsolutePath());
             Statement st = conn.createStatement()) {
            st.execute("""
                    CREATE TABLE libraries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        name TEXT NOT NULL,
                        root_path TEXT NOT NULL UNIQUE,
                        enabled INTEGER NOT NULL DEFAULT 1
                    );
                    """);
            st.execute("""
                    CREATE TABLE clients (
                        client_id TEXT PRIMARY KEY,
                        device_name TEXT NOT NULL,
                        last_seen_at TEXT NOT NULL,
                        force_full_sync INTEGER NOT NULL DEFAULT 0
                    );
                    """);
            st.execute("""
                    INSERT INTO clients(client_id, device_name, last_seen_at, force_full_sync)
                    VALUES ('legacy-dev', 'OldPhone', '2026-12-09T12:00:00Z', 0);
                    """);
        }

        try (ShareStateRepository repo = new ShareStateRepository(legacyDb)) {
            ClientDevice migrated = repo.findClient("legacy-dev").orElseThrow();
            assertEquals("OldPhone", migrated.deviceName());
            assertEquals(1L, migrated.version());
            assertEquals(Instant.parse("2026-12-09T12:00:00Z"), migrated.updatedAt());

            // Optimistic update works immediately on migrated row
            assertTrue(repo.setForceFullSyncIfUnchanged("legacy-dev", true, 1L));
            assertEquals(2L, repo.findClient("legacy-dev").orElseThrow().version());
        }
    }
}
