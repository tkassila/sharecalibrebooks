package com.metait.sharercalibrebooks;

import com.metait.sharercalibrebooks.model.BookEntry;
import com.metait.sharercalibrebooks.model.BookFormat;
import com.metait.sharercalibrebooks.model.BookFormatFile;
import com.metait.sharercalibrebooks.model.BookSyncState;
import com.metait.sharercalibrebooks.model.ClientDevice;
import com.metait.sharercalibrebooks.model.DeliveryRecord;
import com.metait.sharercalibrebooks.model.ShareStatusFilter;
import com.metait.sharercalibrebooks.service.BookSyncStateResolver;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BookSyncStateResolverTest {

    private static BookEntry sampleBook(String uid, String sha256, boolean sharedEnabled) {
        return new BookEntry(
                uid,
                1L,
                "Calibre",
                10L,
                "uuid-10",
                "Sinuhe",
                "sinuhe",
                List.of("Mika Waltari"),
                null,
                null,
                List.of(),
                "Historiallinen romaani",
                "WSOY",
                List.of("fin"),
                null,
                java.util.Map.of("isbn", "9789510345678"),
                5.0,
                true,
                Instant.parse("2026-12-01T10:00:00Z"),
                new BookFormatFile(BookFormat.EPUB, Path.of("/tmp/sinuhe.epub"), 100L, 1000L, sha256),
                "Mika Waltari - Sinuhe.epub",
                "meta-sha-v1",
                sharedEnabled
        );
    }

    private static DeliveryRecord sampleDelivery(String clientId, String uid, String sha256) {
        return new DeliveryRecord(
                1L,
                clientId,
                uid,
                1L,
                10L,
                "sinuhe",
                BookFormat.EPUB,
                "Mika Waltari - Sinuhe.epub",
                sha256,
                "meta-sha-v1",
                1000L,
                Instant.parse("2026-12-01T10:00:00Z"),
                Instant.parse("2026-12-02T10:00:00Z")
        );
    }

    @Test
    void resolvesAllSyncStatesAndFiltersAccurately() {
        ClientDevice device = new ClientDevice("dev-1", "Tablet", Instant.now(), false);
        ClientDevice forcedDevice = new ClientDevice("dev-2", "Phone", Instant.now(), true);

        // 1. New book for selected device
        BookEntry newBook = sampleBook("u1", "sha-v1", true);
        BookSyncState newState = BookSyncStateResolver.resolveState(newBook, device, null, Set.of(), 0);
        assertEquals(BookSyncState.NEW, newState);
        assertTrue(BookSyncStateResolver.matchesFilter(ShareStatusFilter.DEVICE_NEW, newBook, newState, device, 0));
        assertTrue(BookSyncStateResolver.matchesFilter(ShareStatusFilter.DEVICE_PENDING, newBook, newState, device, 0));
        assertTrue(BookSyncStateResolver.matchesFilter(ShareStatusFilter.NEVER_SHARED_ANYWHERE, newBook, newState, device, 0));
        assertFalse(BookSyncStateResolver.matchesFilter(ShareStatusFilter.SHARED_ANYWHERE, newBook, newState, device, 0));

        // 2. Outdated book (delivered with sha-v1, server now has sha-v2)
        BookEntry modifiedBook = sampleBook("u2", "sha-v2", true);
        DeliveryRecord oldDelivery = sampleDelivery("dev-1", "u2", "sha-v1");
        BookSyncState outdatedState = BookSyncStateResolver.resolveState(modifiedBook, device, oldDelivery, Set.of(), 1);
        assertEquals(BookSyncState.OUTDATED, outdatedState);
        assertTrue(BookSyncStateResolver.matchesFilter(ShareStatusFilter.DEVICE_OUTDATED, modifiedBook, outdatedState, device, 1));
        assertTrue(BookSyncStateResolver.matchesFilter(ShareStatusFilter.DEVICE_PENDING, modifiedBook, outdatedState, device, 1));
        assertFalse(BookSyncStateResolver.matchesFilter(ShareStatusFilter.DEVICE_UP_TO_DATE, modifiedBook, outdatedState, device, 1));

        // 3. Up-to-date book (matching sha256) immediately leaves pending / new / never-shared filters
        DeliveryRecord matchingDelivery = sampleDelivery("dev-1", "u2", "sha-v2");
        BookSyncState upToDateState = BookSyncStateResolver.resolveState(modifiedBook, device, matchingDelivery, Set.of(), 1);
        assertEquals(BookSyncState.UP_TO_DATE, upToDateState);
        assertTrue(BookSyncStateResolver.matchesFilter(ShareStatusFilter.DEVICE_UP_TO_DATE, modifiedBook, upToDateState, device, 1));
        assertTrue(BookSyncStateResolver.matchesFilter(ShareStatusFilter.SHARED_ANYWHERE, modifiedBook, upToDateState, device, 1));
        assertFalse(BookSyncStateResolver.matchesFilter(ShareStatusFilter.DEVICE_NEW, modifiedBook, upToDateState, device, 1));
        assertFalse(BookSyncStateResolver.matchesFilter(ShareStatusFilter.DEVICE_OUTDATED, modifiedBook, upToDateState, device, 1));
        assertFalse(BookSyncStateResolver.matchesFilter(ShareStatusFilter.DEVICE_PENDING, modifiedBook, upToDateState, device, 1));
        assertFalse(BookSyncStateResolver.matchesFilter(ShareStatusFilter.NEVER_SHARED_ANYWHERE, modifiedBook, upToDateState, device, 1));

        // 3b. Active transferring state counts as pending
        assertTrue(BookSyncStateResolver.matchesFilter(
                ShareStatusFilter.DEVICE_PENDING, modifiedBook, BookSyncState.TRANSFERRING, device, 0));

        // 4. Individually queued book ("Jaa valittu kirja tälle laitteelle") and forceFullSync device
        BookSyncState queuedIndividual = BookSyncStateResolver.resolveState(modifiedBook, device, matchingDelivery, Set.of("u2"), 1);
        assertEquals(BookSyncState.QUEUED, queuedIndividual);
        assertTrue(BookSyncStateResolver.matchesFilter(ShareStatusFilter.DEVICE_QUEUED, modifiedBook, queuedIndividual, device, 1));
        assertTrue(BookSyncStateResolver.matchesFilter(ShareStatusFilter.DEVICE_PENDING, modifiedBook, queuedIndividual, device, 1));

        BookSyncState queuedForced = BookSyncStateResolver.resolveState(modifiedBook, forcedDevice, matchingDelivery, Set.of(), 1);
        assertEquals(BookSyncState.QUEUED, queuedForced);

        // 5. Excluded book (Jaa unchecked)
        BookEntry excludedBook = sampleBook("u3", "sha-v1", false);
        BookSyncState excludedState = BookSyncStateResolver.resolveState(excludedBook, device, null, Set.of(), 0);
        assertEquals(BookSyncState.EXCLUDED, excludedState);
        assertTrue(BookSyncStateResolver.matchesFilter(ShareStatusFilter.EXCLUDED, excludedBook, excludedState, device, 0));
        assertFalse(BookSyncStateResolver.matchesFilter(ShareStatusFilter.SHARED_ENABLED, excludedBook, excludedState, device, 0));

        // 6. No device selected -> general delivery indicators
        BookSyncState noDeviceNever = BookSyncStateResolver.resolveState(newBook, null, null, Set.of(), 0);
        assertEquals(BookSyncState.NO_DEVICE_NEVER_SHARED, noDeviceNever);
        BookSyncState noDeviceShared = BookSyncStateResolver.resolveState(modifiedBook, null, null, Set.of(), 2);
        assertEquals(BookSyncState.NO_DEVICE_SHARED, noDeviceShared);
        assertTrue(BookSyncStateResolver.matchesFilter(ShareStatusFilter.SHARED_ANYWHERE, modifiedBook, noDeviceShared, null, 2));
        assertFalse(BookSyncStateResolver.matchesFilter(ShareStatusFilter.DEVICE_NEW, newBook, noDeviceNever, null, 0));
    }
}
