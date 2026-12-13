package com.metait.sharercalibrebooks.repository;

import com.metait.sharercalibrebooks.model.BookFormat;
import com.metait.sharercalibrebooks.model.CalibreLibrary;
import org.sqlite.SQLiteConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Strictly read-only reader for Calibre's metadata.db and book files.
 * Never writes to metadata.db or modifies any file inside the Calibre library.
 */
public final class CalibreReadOnlyRepository {

    public record RawCalibreBookFile(
            long libraryId,
            String libraryName,
            long calibreId,
            String calibreUuid,
            String title,
            List<String> authors,
            String series,
            Double seriesIndex,
            List<String> tags,
            String description,
            String publisher,
            List<String> languages,
            Instant pubDate,
            Map<String, String> identifiers,
            Double rating,
            boolean hasCover,
            Instant calibreLastModified,
            BookFormat format,
            Path filePath,
            long fileSize,
            long fileLastModifiedEpochMs
    ) {
    }

    private static final DateTimeFormatter CALIBRE_SPACE_UTC =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter CALIBRE_SPACE_FRAC =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSSSS");

    public List<RawCalibreBookFile> readLibrary(CalibreLibrary library) throws IOException {
        Path dbPath = library.metadataDbPath();
        if (!Files.isRegularFile(dbPath)) {
            throw new IOException("Calibre metadata.db not found at: " + dbPath);
        }

        SQLiteConfig sqliteConfig = new SQLiteConfig();
        sqliteConfig.setReadOnly(true);
        sqliteConfig.setBusyTimeout(5000);
        String jdbcUrl = "jdbc:sqlite:file:" + dbPath.toAbsolutePath() + "?mode=ro";

        try (Connection conn = DriverManager.getConnection(jdbcUrl, sqliteConfig.toProperties())) {
            Map<Long, List<String>> authorsByBook = loadAuthors(conn);
            Map<Long, String> seriesByBook = loadSeries(conn);
            Map<Long, List<String>> tagsByBook = loadTags(conn);
            Map<Long, String> commentsByBook = loadComments(conn);
            Map<Long, String> publishersByBook = loadPublishers(conn);
            Map<Long, List<String>> languagesByBook = loadLanguages(conn);
            Map<Long, Map<String, String>> identifiersByBook = loadIdentifiers(conn);
            Map<Long, Double> ratingsByBook = loadRatings(conn);
            Map<Long, List<DataRow>> dataByBook = loadFormats(conn);

            boolean hasUuidColumn = columnExists(conn, "books", "uuid");
            boolean hasPubdateColumn = columnExists(conn, "books", "pubdate");
            boolean hasCoverColumn = columnExists(conn, "books", "has_cover");

            String sql = "SELECT id, title, path, series_index, last_modified"
                    + (hasUuidColumn ? ", uuid" : ", NULL AS uuid")
                    + (hasPubdateColumn ? ", pubdate" : ", NULL AS pubdate")
                    + (hasCoverColumn ? ", has_cover" : ", 0 AS has_cover")
                    + " FROM books ORDER BY id ASC";

            List<RawCalibreBookFile> results = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long bookId = rs.getLong("id");
                    String title = safeTrim(rs.getString("title"));
                    String relativeBookDir = safeTrim(rs.getString("path"));
                    double rawSeriesIndex = rs.getDouble("series_index");
                    Double seriesIndex = rs.wasNull() ? null : rawSeriesIndex;
                    Instant calibreLastModified = parseCalibreTimestamp(rs.getString("last_modified"));
                    String calibreUuid = emptyToNull(rs.getString("uuid"));
                    Instant pubDate = parseCalibreTimestamp(rs.getString("pubdate"));
                    boolean hasCover = rs.getInt("has_cover") != 0;

                    List<DataRow> formats = dataByBook.getOrDefault(bookId, List.of());
                    if (formats.isEmpty() || relativeBookDir.isEmpty()) {
                        continue;
                    }

                    Path bookDir = library.rootPath().resolve(relativeBookDir).normalize();
                    if (!bookDir.startsWith(library.rootPath().normalize()) || !Files.isDirectory(bookDir)) {
                        continue;
                    }

                    List<String> authors = authorsByBook.getOrDefault(bookId, List.of());
                    String series = seriesByBook.get(bookId);
                    List<String> tags = tagsByBook.getOrDefault(bookId, List.of());
                    String description = commentsByBook.get(bookId);
                    String publisher = publishersByBook.get(bookId);
                    List<String> languages = languagesByBook.getOrDefault(bookId, List.of());
                    Map<String, String> identifiers = identifiersByBook.getOrDefault(bookId, Map.of());
                    Double rating = ratingsByBook.get(bookId);

                    for (DataRow dataRow : formats) {
                        Optional<Path> resolvedFile = resolveBookFile(bookDir, dataRow.name(), dataRow.format());
                        if (resolvedFile.isEmpty()) {
                            continue;
                        }
                        Path filePath = resolvedFile.get();
                        long fileSize = Files.size(filePath);
                        long fileMtime = Files.getLastModifiedTime(filePath).toMillis();
                        Instant effectiveModified = calibreLastModified != null
                                ? calibreLastModified
                                : Instant.ofEpochMilli(fileMtime);

                        results.add(new RawCalibreBookFile(
                                library.id(),
                                library.name(),
                                bookId,
                                calibreUuid,
                                title.isEmpty() ? dataRow.name() : title,
                                authors,
                                series,
                                series != null ? seriesIndex : null,
                                tags,
                                description,
                                publisher,
                                languages,
                                pubDate,
                                identifiers,
                                rating,
                                hasCover,
                                effectiveModified,
                                dataRow.format(),
                                filePath,
                                fileSize,
                                fileMtime
                        ));
                    }
                }
            }
            return results;
        } catch (SQLException e) {
            throw new IOException("Failed to read Calibre metadata.db at " + dbPath + ": " + e.getMessage(), e);
        }
    }

    private Optional<Path> resolveBookFile(Path bookDir, String baseName, BookFormat format) {
        String expectedLower = baseName + "." + format.extension();
        Path direct = bookDir.resolve(expectedLower);
        if (Files.isRegularFile(direct) && Files.isReadable(direct)) {
            return Optional.of(direct);
        }
        String expectedUpper = baseName + "." + format.extension().toUpperCase(Locale.ROOT);
        Path upper = bookDir.resolve(expectedUpper);
        if (Files.isRegularFile(upper) && Files.isReadable(upper)) {
            return Optional.of(upper);
        }
        try (Stream<Path> files = Files.list(bookDir)) {
            return files
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().equalsIgnoreCase(expectedLower))
                    .findFirst();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private Map<Long, List<String>> loadAuthors(Connection conn) throws SQLException {
        Map<Long, List<String>> map = new HashMap<>();
        if (!tableExists(conn, "authors") || !tableExists(conn, "books_authors_link")) {
            return map;
        }
        String sql = """
                SELECT bal.book, a.name
                FROM books_authors_link bal
                JOIN authors a ON a.id = bal.author
                ORDER BY bal.id ASC
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                long bookId = rs.getLong(1);
                String name = safeTrim(rs.getString(2));
                if (!name.isEmpty()) {
                    map.computeIfAbsent(bookId, k -> new ArrayList<>()).add(name);
                }
            }
        }
        return map;
    }

    private Map<Long, String> loadSeries(Connection conn) throws SQLException {
        Map<Long, String> map = new HashMap<>();
        if (!tableExists(conn, "series") || !tableExists(conn, "books_series_link")) {
            return map;
        }
        String sql = """
                SELECT bsl.book, s.name
                FROM books_series_link bsl
                JOIN series s ON s.id = bsl.series
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String name = safeTrim(rs.getString(2));
                if (!name.isEmpty()) {
                    map.put(rs.getLong(1), name);
                }
            }
        }
        return map;
    }

    private Map<Long, List<String>> loadTags(Connection conn) throws SQLException {
        Map<Long, List<String>> map = new HashMap<>();
        if (!tableExists(conn, "tags") || !tableExists(conn, "books_tags_link")) {
            return map;
        }
        String sql = """
                SELECT btl.book, t.name
                FROM books_tags_link btl
                JOIN tags t ON t.id = btl.tag
                ORDER BY t.name ASC
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String name = safeTrim(rs.getString(2));
                if (!name.isEmpty()) {
                    map.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(name);
                }
            }
        }
        return map;
    }

    private Map<Long, String> loadComments(Connection conn) throws SQLException {
        Map<Long, String> map = new HashMap<>();
        if (!tableExists(conn, "comments")) {
            return map;
        }
        String sql = "SELECT book, text FROM comments";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String text = emptyToNull(rs.getString("text"));
                if (text != null) {
                    map.put(rs.getLong("book"), text);
                }
            }
        }
        return map;
    }

    private Map<Long, String> loadPublishers(Connection conn) throws SQLException {
        Map<Long, String> map = new HashMap<>();
        if (!tableExists(conn, "publishers") || !tableExists(conn, "books_publishers_link")) {
            return map;
        }
        String sql = """
                SELECT bpl.book, p.name
                FROM books_publishers_link bpl
                JOIN publishers p ON p.id = bpl.publisher
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String name = emptyToNull(rs.getString(2));
                if (name != null) {
                    map.put(rs.getLong(1), name);
                }
            }
        }
        return map;
    }

    private Map<Long, List<String>> loadLanguages(Connection conn) throws SQLException {
        Map<Long, List<String>> map = new HashMap<>();
        if (!tableExists(conn, "languages") || !tableExists(conn, "books_languages_link")) {
            return map;
        }
        String sql = """
                SELECT bll.book, l.lang_code
                FROM books_languages_link bll
                JOIN languages l ON l.id = bll.lang_code
                ORDER BY bll.item_order ASC, bll.id ASC
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String code = safeTrim(rs.getString(2));
                if (!code.isEmpty()) {
                    map.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(code);
                }
            }
        } catch (SQLException ignored) {
            // Older/minimal schemas without item_order column
            String fallback = """
                    SELECT bll.book, l.lang_code
                    FROM books_languages_link bll
                    JOIN languages l ON l.id = bll.lang_code
                    """;
            try (PreparedStatement ps = conn.prepareStatement(fallback);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String code = safeTrim(rs.getString(2));
                    if (!code.isEmpty()) {
                        map.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(code);
                    }
                }
            }
        }
        return map;
    }

    private Map<Long, Map<String, String>> loadIdentifiers(Connection conn) throws SQLException {
        Map<Long, Map<String, String>> map = new HashMap<>();
        if (!tableExists(conn, "identifiers")) {
            return map;
        }
        String sql = "SELECT book, type, val FROM identifiers ORDER BY type ASC";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String type = safeTrim(rs.getString("type")).toLowerCase(Locale.ROOT);
                String val = safeTrim(rs.getString("val"));
                if (!type.isEmpty() && !val.isEmpty()) {
                    map.computeIfAbsent(rs.getLong("book"), k -> new LinkedHashMap<>()).put(type, val);
                }
            }
        }
        return map;
    }

    private Map<Long, Double> loadRatings(Connection conn) throws SQLException {
        Map<Long, Double> map = new HashMap<>();
        if (!tableExists(conn, "ratings") || !tableExists(conn, "books_ratings_link")) {
            return map;
        }
        String sql = """
                SELECT brl.book, r.rating
                FROM books_ratings_link brl
                JOIN ratings r ON r.id = brl.rating
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                int raw = rs.getInt(2);
                if (!rs.wasNull() && raw > 0) {
                    // Calibre stores ratings on a 0..10 scale (2 = 1 star, 10 = 5 stars)
                    map.put(rs.getLong(1), raw / 2.0);
                }
            }
        }
        return map;
    }

    private Map<Long, List<DataRow>> loadFormats(Connection conn) throws SQLException {
        Map<Long, List<DataRow>> map = new HashMap<>();
        String sql = "SELECT book, format, name FROM data ORDER BY book ASC, format ASC";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                long bookId = rs.getLong("book");
                Optional<BookFormat> format = BookFormat.fromString(rs.getString("format"));
                String name = safeTrim(rs.getString("name"));
                if (format.isPresent() && !name.isEmpty()) {
                    map.computeIfAbsent(bookId, k -> new ArrayList<>())
                            .add(new DataRow(format.get(), name));
                }
            }
        }
        return map;
    }

    private boolean tableExists(Connection conn, String tableName) throws SQLException {
        String sql = "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, tableName);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private boolean columnExists(Connection conn, String tableName, String columnName) throws SQLException {
        String sql = "PRAGMA table_info(" + tableName + ")";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                if (columnName.equalsIgnoreCase(rs.getString("name"))) {
                    return true;
                }
            }
        }
        return false;
    }

    static Instant parseCalibreTimestamp(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        try {
            return Instant.parse(trimmed);
        } catch (DateTimeParseException ignored) {
        }
        String isoCandidate = trimmed.replace(' ', 'T');
        try {
            return OffsetDateTime.parse(isoCandidate).toInstant();
        } catch (DateTimeParseException ignored) {
        }
        try {
            return LocalDateTime.parse(trimmed, CALIBRE_SPACE_FRAC).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return LocalDateTime.parse(trimmed, CALIBRE_SPACE_UTC).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
        }
        return null;
    }

    private static String safeTrim(String value) {
        return value == null ? "" : value.trim();
    }

    private static String emptyToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private record DataRow(BookFormat format, String name) {
    }
}
