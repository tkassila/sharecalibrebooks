package com.metait.sharercalibrebooks.service;

import com.metait.sharercalibrebooks.model.BookFormat;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Produces deterministic, filesystem-safe book filenames for Android's /Books directory
 * while preserving Unicode letters such as Finnish diacritics (ä, ö, å).
 */
public final class FilenameSanitizer {

    private static final int MAX_BASE_LENGTH = 140;
    private static final Pattern INVALID_CHARS = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]+");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");
    private static final Pattern MULTI_DASH = Pattern.compile("-{2,}");

    private FilenameSanitizer() {
    }

    /**
     * Normalizes a title or author string for resilient fallback matching.
     */
    public static String normalizeForMatching(String input) {
        if (input == null || input.isBlank()) {
            return "";
        }
        String normalized = Normalizer.normalize(input.trim(), Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT);
        normalized = MULTI_SPACE.matcher(normalized).replaceAll(" ");
        return normalized;
    }

    /**
     * Builds a sanitized target filename for a book, avoiding collisions against already-claimed names.
     */
    public static String buildUniqueTargetFileName(
            List<String> authors,
            String title,
            long calibreId,
            BookFormat format,
            Set<String> usedLowercaseNames
    ) {
        String authorPart = (authors == null || authors.isEmpty()) ? "" : sanitizeSegment(authors.get(0));
        String titlePart = sanitizeSegment(title);
        if (titlePart.isEmpty()) {
            titlePart = "Book_" + calibreId;
        }

        String base = authorPart.isEmpty() ? titlePart : authorPart + " - " + titlePart;
        base = trimBaseLength(base, MAX_BASE_LENGTH);

        String ext = "." + format.extension();
        String candidate = base + ext;
        if (usedLowercaseNames.add(candidate.toLowerCase(Locale.ROOT))) {
            return candidate;
        }

        String withId = trimBaseLength(base, MAX_BASE_LENGTH - 16) + " (" + calibreId + ")" + ext;
        if (usedLowercaseNames.add(withId.toLowerCase(Locale.ROOT))) {
            return withId;
        }

        int suffix = 2;
        while (true) {
            String numbered = trimBaseLength(base, MAX_BASE_LENGTH - 24)
                    + " (" + calibreId + "-" + suffix + ")" + ext;
            if (usedLowercaseNames.add(numbered.toLowerCase(Locale.ROOT))) {
                return numbered;
            }
            suffix++;
        }
    }

    public static String sanitizeSegment(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String nfc = Normalizer.normalize(raw, Normalizer.Form.NFC);
        String replaced = INVALID_CHARS.matcher(nfc).replaceAll(" ");
        replaced = MULTI_SPACE.matcher(replaced).replaceAll(" ").trim();
        replaced = MULTI_DASH.matcher(replaced).replaceAll("-");
        // Avoid trailing dots or spaces which cause issues on FAT32/exFAT/Android filesystems
        while (replaced.endsWith(".") || replaced.endsWith(" ")) {
            replaced = replaced.substring(0, replaced.length() - 1);
        }
        while (replaced.startsWith(".")) {
            replaced = replaced.substring(1).trim();
        }
        return replaced;
    }

    private static String trimBaseLength(String value, int maxLen) {
        if (value.length() <= maxLen) {
            return value;
        }
        String trimmed = value.substring(0, maxLen).trim();
        while (trimmed.endsWith(".") || trimmed.endsWith("-")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
        }
        return trimmed.isEmpty() ? "book" : trimmed;
    }
}
