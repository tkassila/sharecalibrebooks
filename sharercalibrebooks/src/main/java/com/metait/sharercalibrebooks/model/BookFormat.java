package com.metait.sharercalibrebooks.model;

import java.util.Locale;
import java.util.Optional;

/**
 * Supported e-book formats shared from Calibre libraries, ordered by export preference:
 * PDF (1) > EPUB (2) > MOBI (3).
 */
public enum BookFormat {
    PDF("pdf", "application/pdf", 1),
    EPUB("epub", "application/epub+zip", 2),
    MOBI("mobi", "application/x-mobipocket-ebook", 3);

    private final String extension;
    private final String mimeType;
    private final int exportPriority;

    BookFormat(String extension, String mimeType, int exportPriority) {
        this.extension = extension;
        this.mimeType = mimeType;
        this.exportPriority = exportPriority;
    }

    public String extension() {
        return extension;
    }

    public String mimeType() {
        return mimeType;
    }

    /**
     * Lower number means higher preference when multiple formats exist for the same book title.
     */
    public int exportPriority() {
        return exportPriority;
    }

    public static Optional<BookFormat> fromString(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        return switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "EPUB" -> Optional.of(EPUB);
            case "PDF" -> Optional.of(PDF);
            case "MOBI" -> Optional.of(MOBI);
            default -> Optional.empty();
        };
    }
}
