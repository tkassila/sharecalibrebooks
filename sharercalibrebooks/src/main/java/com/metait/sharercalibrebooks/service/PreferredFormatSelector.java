package com.metait.sharercalibrebooks.service;

import com.metait.sharercalibrebooks.model.BookFormat;
import com.metait.sharercalibrebooks.repository.CalibreReadOnlyRepository.RawCalibreBookFile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Selects only the single preferred format per book title when multiple formats exist:
 * PDF (1) > EPUB (2) > MOBI (3).
 *
 * Rules:
 * 1) Within the same Calibre book (libraryId + calibreId), always keep only the highest-priority format.
 * 2) Across different Calibre entries sharing the exact same non-generic title (different editions have
 *    different titles and remain separate), keep only entries matching the best available format for that title.
 * 3) Generic placeholder titles ("unknown", "tuntematon", blank) are only deduplicated per calibreId so
 *    distinct untitled books are not discarded.
 */
public final class PreferredFormatSelector {

    private static final Set<String> GENERIC_TITLES = Set.of("", "unknown", "tuntematon");

    private PreferredFormatSelector() {
    }

    public static List<RawCalibreBookFile> selectPreferredFormats(List<RawCalibreBookFile> rawFiles) {
        if (rawFiles == null || rawFiles.isEmpty()) {
            return List.of();
        }

        // Step 1: Per (libraryId, calibreId), keep only the single highest-priority format (PDF > EPUB > MOBI)
        record BookIdKey(long libraryId, long calibreId) {
        }
        Map<BookIdKey, RawCalibreBookFile> bestByCalibreId = new LinkedHashMap<>();
        for (RawCalibreBookFile file : rawFiles) {
            BookIdKey key = new BookIdKey(file.libraryId(), file.calibreId());
            RawCalibreBookFile existing = bestByCalibreId.get(key);
            if (existing == null || isHigherPriority(file.format(), existing.format())) {
                bestByCalibreId.put(key, file);
            }
        }

        // Step 2: For non-generic titles, find the best format available for each normalized title
        Map<String, BookFormat> bestFormatByTitle = new HashMap<>();
        for (RawCalibreBookFile file : bestByCalibreId.values()) {
            String normalizedTitle = FilenameSanitizer.normalizeForMatching(file.title());
            if (GENERIC_TITLES.contains(normalizedTitle)) {
                continue;
            }
            BookFormat currentBest = bestFormatByTitle.get(normalizedTitle);
            if (currentBest == null || isHigherPriority(file.format(), currentBest)) {
                bestFormatByTitle.put(normalizedTitle, file.format());
            }
        }

        // Keep entries that match the winning format for their title (or generic-title books kept per calibreId)
        List<RawCalibreBookFile> selected = new ArrayList<>(bestByCalibreId.size());
        for (RawCalibreBookFile file : bestByCalibreId.values()) {
            String normalizedTitle = FilenameSanitizer.normalizeForMatching(file.title());
            if (GENERIC_TITLES.contains(normalizedTitle)) {
                selected.add(file);
                continue;
            }
            BookFormat winningFormat = bestFormatByTitle.get(normalizedTitle);
            if (file.format() == winningFormat) {
                selected.add(file);
            }
        }
        return selected;
    }

    private static boolean isHigherPriority(BookFormat candidate, BookFormat existing) {
        return candidate.exportPriority() < existing.exportPriority();
    }
}
