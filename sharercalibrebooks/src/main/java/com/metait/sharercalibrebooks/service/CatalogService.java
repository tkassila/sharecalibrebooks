package com.metait.sharercalibrebooks.service;

import com.metait.sharercalibrebooks.model.BookEntry;
import com.metait.sharercalibrebooks.model.BookFormatFile;
import com.metait.sharercalibrebooks.model.CalibreLibrary;
import com.metait.sharercalibrebooks.repository.CalibreReadOnlyRepository;
import com.metait.sharercalibrebooks.repository.ShareStateRepository;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Scans configured Calibre libraries (strictly read-only), resolves stable book identities,
 * computes SHA-256 digests, and assigns collision-free Android /Books target filenames.
 */
public final class CatalogService {

    private final CalibreReadOnlyRepository calibreRepository;
    private final ShareStateRepository stateRepository;
    private final FileHashService fileHashService;
    private final ReentrantLock lock = new ReentrantLock();

    private volatile List<BookEntry> cachedEntries = List.of();
    private volatile Map<String, BookEntry> entriesByUid = Map.of();

    public CatalogService(
            CalibreReadOnlyRepository calibreRepository,
            ShareStateRepository stateRepository,
            FileHashService fileHashService
    ) {
        this.calibreRepository = calibreRepository;
        this.stateRepository = stateRepository;
        this.fileHashService = fileHashService;
    }

    public CalibreLibrary addLibrary(String name, Path rootPath) throws IOException {
        Path metadataDb = rootPath.resolve("metadata.db");
        if (!java.nio.file.Files.isRegularFile(metadataDb)) {
            throw new IOException("Selected folder does not contain Calibre metadata.db: " + rootPath);
        }
        CalibreLibrary library = stateRepository.addOrUpdateLibrary(name, rootPath);
        refreshCatalog();
        return library;
    }

    public void removeLibrary(long libraryId) throws IOException {
        stateRepository.removeLibrary(libraryId);
        refreshCatalog();
    }

    public List<CalibreLibrary> listLibraries() {
        return stateRepository.listLibraries();
    }

    /**
     * Re-scans all enabled Calibre libraries and updates the in-memory catalog snapshot.
     */
    public List<BookEntry> refreshCatalog() throws IOException {
        lock.lock();
        try {
            List<CalibreLibrary> libraries = stateRepository.listLibraries();
            List<BookEntry> entries = new ArrayList<>();
            Map<String, BookEntry> byUid = new HashMap<>();
            Set<String> usedLowercaseNames = new HashSet<>();

            for (CalibreLibrary library : libraries) {
                if (!library.enabled()) {
                    continue;
                }
                List<CalibreReadOnlyRepository.RawCalibreBookFile> rawFiles =
                        PreferredFormatSelector.selectPreferredFormats(calibreRepository.readLibrary(library));
                Set<Long> liveCalibreIds = new HashSet<>(rawFiles.size());
                for (CalibreReadOnlyRepository.RawCalibreBookFile raw : rawFiles) {
                    liveCalibreIds.add(raw.calibreId());
                }
                Set<String> claimedUidsInLibrary = new HashSet<>(rawFiles.size());

                for (CalibreReadOnlyRepository.RawCalibreBookFile raw : rawFiles) {
                    String sha256 = fileHashService.sha256Hex(
                            raw.filePath(),
                            raw.fileSize(),
                            raw.fileLastModifiedEpochMs()
                    );
                    String normalizedTitle = FilenameSanitizer.normalizeForMatching(raw.title());
                    String authorKey = FilenameSanitizer.normalizeForMatching(String.join(", ", raw.authors()));

                    ShareStateRepository.BookIdentity identity = stateRepository.resolveOrCreateBookIdentity(
                            raw.libraryId(),
                            raw.calibreId(),
                            normalizedTitle,
                            authorKey,
                            raw.format(),
                            sha256,
                            claimedUidsInLibrary,
                            liveCalibreIds
                    );
                    claimedUidsInLibrary.add(identity.bookUid());

                    String targetFileName = FilenameSanitizer.buildUniqueTargetFileName(
                            raw.authors(),
                            raw.title(),
                            raw.calibreId(),
                            raw.format(),
                            usedLowercaseNames
                    );

                    String metadataSha256 = computeMetadataSha256(raw, targetFileName);

                    BookEntry entry = new BookEntry(
                            identity.bookUid(),
                            raw.libraryId(),
                            raw.libraryName(),
                            raw.calibreId(),
                            raw.calibreUuid(),
                            raw.title(),
                            normalizedTitle,
                            List.copyOf(raw.authors()),
                            raw.series(),
                            raw.seriesIndex(),
                            List.copyOf(raw.tags()),
                            raw.description(),
                            raw.publisher(),
                            List.copyOf(raw.languages()),
                            raw.pubDate(),
                            Map.copyOf(raw.identifiers()),
                            raw.rating(),
                            raw.hasCover(),
                            raw.calibreLastModified(),
                            new BookFormatFile(
                                    raw.format(),
                                    raw.filePath(),
                                    raw.fileSize(),
                                    raw.fileLastModifiedEpochMs(),
                                    sha256
                            ),
                            targetFileName,
                            metadataSha256,
                            identity.sharedEnabled()
                    );

                    entries.add(entry);
                    byUid.put(entry.bookUid(), entry);
                }
            }

            this.cachedEntries = List.copyOf(entries);
            this.entriesByUid = Map.copyOf(byUid);
            return this.cachedEntries;
        } finally {
            lock.unlock();
        }
    }

    public List<BookEntry> getCatalog() {
        return cachedEntries;
    }

    public Optional<BookEntry> findByBookUid(String bookUid) {
        return Optional.ofNullable(entriesByUid.get(bookUid));
    }

    public void setBookSharedEnabled(String bookUid, boolean enabled) {
        stateRepository.setBookSharedEnabled(bookUid, enabled);
        lock.lock();
        try {
            List<BookEntry> updated = new ArrayList<>(cachedEntries.size());
            Map<String, BookEntry> updatedMap = new HashMap<>(entriesByUid.size());
            for (BookEntry entry : cachedEntries) {
                BookEntry next = entry.bookUid().equals(bookUid)
                        ? new BookEntry(
                        entry.bookUid(),
                        entry.libraryId(),
                        entry.libraryName(),
                        entry.calibreId(),
                        entry.calibreUuid(),
                        entry.title(),
                        entry.normalizedTitle(),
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
                        entry.calibreLastModified(),
                        entry.formatFile(),
                        entry.targetFileName(),
                        entry.metadataSha256(),
                        enabled)
                        : entry;
                updated.add(next);
                updatedMap.put(next.bookUid(), next);
            }
            this.cachedEntries = List.copyOf(updated);
            this.entriesByUid = Map.copyOf(updatedMap);
        } finally {
            lock.unlock();
        }
    }

    private static String computeMetadataSha256(
            CalibreReadOnlyRepository.RawCalibreBookFile raw,
            String targetFileName
    ) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("file=").append(targetFileName).append('\n');
        sb.append("uuid=").append(nullSafe(raw.calibreUuid())).append('\n');
        sb.append("title=").append(nullSafe(raw.title())).append('\n');
        sb.append("authors=").append(String.join("|", raw.authors())).append('\n');
        sb.append("series=").append(nullSafe(raw.series())).append('\n');
        sb.append("seriesIndex=").append(raw.seriesIndex() != null ? raw.seriesIndex() : "").append('\n');
        sb.append("tags=").append(String.join("|", raw.tags())).append('\n');
        sb.append("description=").append(nullSafe(raw.description())).append('\n');
        sb.append("publisher=").append(nullSafe(raw.publisher())).append('\n');
        sb.append("languages=").append(String.join("|", raw.languages())).append('\n');
        sb.append("pubDate=").append(raw.pubDate() != null ? raw.pubDate().toString() : "").append('\n');
        sb.append("rating=").append(raw.rating() != null ? raw.rating() : "").append('\n');
        sb.append("hasCover=").append(raw.hasCover()).append('\n');
        for (Map.Entry<String, String> id : raw.identifiers().entrySet()) {
            sb.append("id:").append(id.getKey()).append('=').append(id.getValue()).append('\n');
        }
        return FileHashService.sha256Utf8(sb.toString());
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }
}
