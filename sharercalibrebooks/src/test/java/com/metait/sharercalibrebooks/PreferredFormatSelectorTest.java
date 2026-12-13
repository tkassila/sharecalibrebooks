package com.metait.sharercalibrebooks;

import com.metait.sharercalibrebooks.model.BookFormat;
import com.metait.sharercalibrebooks.repository.CalibreReadOnlyRepository.RawCalibreBookFile;
import com.metait.sharercalibrebooks.service.PreferredFormatSelector;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PreferredFormatSelectorTest {

    private static RawCalibreBookFile raw(long calibreId, String title, BookFormat format) {
        return new RawCalibreBookFile(
                1L,
                "Calibre",
                calibreId,
                "uuid-" + calibreId,
                title,
                List.of("Author"),
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                null,
                java.util.Map.of(),
                null,
                false,
                Instant.parse("2026-12-01T10:00:00Z"),
                format,
                Path.of("/tmp/" + calibreId + "." + format.extension()),
                100L,
                1000L
        );
    }

    @Test
    void prefersPdfOverEpubOverMobiPerTitleWhileKeepingDifferentEditionsSeparate() {
        List<RawCalibreBookFile> input = List.of(
                // 1) Same calibreId with all 3 formats -> only PDF
                raw(1, "Clean Code", BookFormat.MOBI),
                raw(1, "Clean Code", BookFormat.EPUB),
                raw(1, "Clean Code", BookFormat.PDF),

                // 2) Same calibreId with EPUB + MOBI (no PDF) -> only EPUB
                raw(2, "Seitsemän veljestä", BookFormat.MOBI),
                raw(2, "Seitsemän veljestä", BookFormat.EPUB),

                // 3) MOBI only -> MOBI kept
                raw(3, "Täällä Pohjantähden alla", BookFormat.MOBI),

                // 4) Same title split across different calibreIds -> only PDF wins
                raw(10, "Understanding Astro", BookFormat.EPUB),
                raw(11, "Understanding Astro", BookFormat.PDF),
                raw(12, "Understanding Astro", BookFormat.MOBI),

                // 5) Different editions have different titles -> BOTH kept
                raw(20, "Spring in Action, Second Edition", BookFormat.EPUB),
                raw(21, "Spring in Action, Third Edition", BookFormat.PDF),

                // 6) Generic "Unknown" books: deduplicated per calibreId, distinct IDs preserved
                raw(30, "Unknown", BookFormat.EPUB),
                raw(30, "Unknown", BookFormat.PDF),
                raw(31, "Unknown", BookFormat.EPUB)
        );

        List<RawCalibreBookFile> selected = PreferredFormatSelector.selectPreferredFormats(input);

        assertEquals(8, selected.size());
        assertTrue(selected.stream().anyMatch(f -> f.calibreId() == 1 && f.format() == BookFormat.PDF));
        assertTrue(selected.stream().noneMatch(f -> f.calibreId() == 1 && f.format() != BookFormat.PDF));

        assertTrue(selected.stream().anyMatch(f -> f.calibreId() == 2 && f.format() == BookFormat.EPUB));
        assertTrue(selected.stream().noneMatch(f -> f.calibreId() == 2 && f.format() == BookFormat.MOBI));

        assertTrue(selected.stream().anyMatch(f -> f.calibreId() == 3 && f.format() == BookFormat.MOBI));

        assertTrue(selected.stream().anyMatch(f -> f.calibreId() == 11 && f.format() == BookFormat.PDF));
        assertTrue(selected.stream().noneMatch(f -> f.calibreId() == 10 || f.calibreId() == 12));

        assertTrue(selected.stream().anyMatch(f -> f.calibreId() == 20 && f.format() == BookFormat.EPUB));
        assertTrue(selected.stream().anyMatch(f -> f.calibreId() == 21 && f.format() == BookFormat.PDF));

        assertTrue(selected.stream().anyMatch(f -> f.calibreId() == 30 && f.format() == BookFormat.PDF));
        assertTrue(selected.stream().noneMatch(f -> f.calibreId() == 30 && f.format() == BookFormat.EPUB));
        assertTrue(selected.stream().anyMatch(f -> f.calibreId() == 31 && f.format() == BookFormat.EPUB));
    }
}
