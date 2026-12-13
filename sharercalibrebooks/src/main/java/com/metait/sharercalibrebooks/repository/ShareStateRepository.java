package com.metait.sharercalibrebooks.repository;

import com.metait.sharercalibrebooks.model.BookFormat;
import com.metait.sharercalibrebooks.model.CalibreLibrary;
import com.metait.sharercalibrebooks.model.ClientDevice;
import com.metait.sharercalibrebooks.model.DeliveryRecord;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Server-owned SQLite database storing configured Calibre libraries, stable book identities,
 * sharing rules, registered client devices, and per-device delivery history.
 * Uses ReentrantLock (rather than synchronized) to remain Java 21 virtual-thread friendly.
 */
public final class ShareStateRepository implements AutoCloseable {

    public record BookIdentity(
            String bookUid,
            long libraryId,
            long calibreId,
            String normalizedTitle,
            String authorKey,
            BookFormat format,
            String lastSha256,
            boolean sharedEnabled,
            long version,
            Instant updatedAt
    ) {
        public BookIdentity(
                String bookUid,
                long libraryId,
                long calibreId,
                String normalizedTitle,
                String authorKey,
                BookFormat format,
                String lastSha256,
                boolean sharedEnabled
        ) {
            this(bookUid, libraryId, calibreId, normalizedTitle, authorKey, format, lastSha256,
                    sharedEnabled, 1L, Instant.EPOCH);
        }
    }

    private final Path dbPath;
    private final ReentrantLock lock = new ReentrantLock();
    private final Connection connection;

    public ShareStateRepository(Path dbPath) throws IOException {
        this.dbPath = dbPath;
        Path parent = dbPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try {
            this.connection = DriverManager.getConnection("jdbc:sqlite:" + dbPath.toAbsolutePath());
            initSchema();
        } catch (SQLException e) {
            throw new IOException("Failed to initialize share state database at " + dbPath, e);
        }
    }

    private void initSchema() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON;");
            st.execute("PRAGMA journal_mode = WAL;");
            st.execute("PRAGMA busy_timeout = 5000;");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS libraries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        name TEXT NOT NULL,
                        root_path TEXT NOT NULL UNIQUE,
                        enabled INTEGER NOT NULL DEFAULT 1,
                        updated_at TEXT,
                        version INTEGER NOT NULL DEFAULT 1
                    );
                    """);
            ensureColumnExists(st, "libraries", "updated_at", "TEXT");
            ensureColumnExists(st, "libraries", "version", "INTEGER NOT NULL DEFAULT 1");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS book_identity (
                        book_uid TEXT PRIMARY KEY,
                        library_id INTEGER NOT NULL,
                        calibre_id INTEGER NOT NULL,
                        normalized_title TEXT NOT NULL,
                        author_key TEXT NOT NULL,
                        format TEXT NOT NULL,
                        last_sha256 TEXT,
                        shared_enabled INTEGER NOT NULL DEFAULT 1,
                        updated_at TEXT,
                        version INTEGER NOT NULL DEFAULT 1,
                        FOREIGN KEY (library_id) REFERENCES libraries(id) ON DELETE CASCADE
                    );
                    """);
            ensureColumnExists(st, "book_identity", "updated_at", "TEXT");
            ensureColumnExists(st, "book_identity", "version", "INTEGER NOT NULL DEFAULT 1");
            st.execute("CREATE INDEX IF NOT EXISTS idx_book_identity_calibre ON book_identity(library_id, calibre_id, format);");
            st.execute("CREATE INDEX IF NOT EXISTS idx_book_identity_title ON book_identity(library_id, normalized_title, format);");
            st.execute("CREATE INDEX IF NOT EXISTS idx_book_identity_sha ON book_identity(library_id, last_sha256, format);");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS clients (
                        client_id TEXT PRIMARY KEY,
                        device_name TEXT NOT NULL,
                        device_model TEXT,
                        last_seen_at TEXT NOT NULL,
                        force_full_sync INTEGER NOT NULL DEFAULT 0,
                        updated_at TEXT,
                        version INTEGER NOT NULL DEFAULT 1
                    );
                    """);
            ensureColumnExists(st, "clients", "device_model", "TEXT");
            ensureColumnExists(st, "clients", "updated_at", "TEXT");
            ensureColumnExists(st, "clients", "version", "INTEGER NOT NULL DEFAULT 1");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS client_deliveries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        client_id TEXT NOT NULL,
                        book_uid TEXT NOT NULL,
                        library_id INTEGER NOT NULL,
                        calibre_id INTEGER NOT NULL,
                        normalized_title TEXT NOT NULL,
                        format TEXT NOT NULL,
                        target_file_name TEXT NOT NULL,
                        sha256 TEXT NOT NULL,
                        metadata_sha256 TEXT,
                        file_mtime_epoch_ms INTEGER NOT NULL,
                        calibre_last_modified TEXT,
                        shared_at TEXT NOT NULL,
                        updated_at TEXT,
                        version INTEGER NOT NULL DEFAULT 1,
                        UNIQUE(client_id, book_uid),
                        FOREIGN KEY (client_id) REFERENCES clients(client_id) ON DELETE CASCADE
                    );
                    """);
            ensureColumnExists(st, "client_deliveries", "metadata_sha256", "TEXT");
            ensureColumnExists(st, "client_deliveries", "updated_at", "TEXT");
            ensureColumnExists(st, "client_deliveries", "version", "INTEGER NOT NULL DEFAULT 1");
            st.execute("CREATE INDEX IF NOT EXISTS idx_deliveries_client_title ON client_deliveries(client_id, normalized_title, format);");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS client_book_resend (
                        client_id TEXT NOT NULL,
                        book_uid TEXT NOT NULL,
                        queued_at TEXT NOT NULL,
                        PRIMARY KEY (client_id, book_uid),
                        FOREIGN KEY (client_id) REFERENCES clients(client_id) ON DELETE CASCADE
                    );
                    """);
        }
    }

    private void ensureColumnExists(Statement st, String table, String column, String sqlType) throws SQLException {
        boolean found = false;
        try (ResultSet rs = st.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                if (column.equalsIgnoreCase(rs.getString("name"))) {
                    found = true;
                    break;
                }
            }
        }
        if (!found) {
            st.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + sqlType + ";");
        }
    }

    // --- Libraries ---

    public CalibreLibrary addOrUpdateLibrary(String name, Path rootPath) {
        lock.lock();
        try {
            String normalizedPath = rootPath.toAbsolutePath().normalize().toString();
            String effectiveName = (name == null || name.isBlank())
                    ? rootPath.getFileName().toString()
                    : name.trim();

            String nowIso = Instant.now().toString();
            try (PreparedStatement find = connection.prepareStatement(
                    "SELECT id, name, root_path, enabled FROM libraries WHERE root_path = ?")) {
                find.setString(1, normalizedPath);
                try (ResultSet rs = find.executeQuery()) {
                    if (rs.next()) {
                        long id = rs.getLong("id");
                        try (PreparedStatement upd = connection.prepareStatement(
                                "UPDATE libraries SET name = ?, enabled = 1, updated_at = ?, version = version + 1 WHERE id = ?")) {
                            upd.setString(1, effectiveName);
                            upd.setString(2, nowIso);
                            upd.setLong(3, id);
                            upd.executeUpdate();
                        }
                        return new CalibreLibrary(id, effectiveName, Path.of(normalizedPath), true);
                    }
                }
            }

            try (PreparedStatement ins = connection.prepareStatement(
                    "INSERT INTO libraries(name, root_path, enabled, updated_at, version) VALUES (?, ?, 1, ?, 1)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ins.setString(1, effectiveName);
                ins.setString(2, normalizedPath);
                ins.setString(3, nowIso);
                ins.executeUpdate();
                try (ResultSet keys = ins.getGeneratedKeys()) {
                    long id = keys.next() ? keys.getLong(1) : -1L;
                    return new CalibreLibrary(id, effectiveName, Path.of(normalizedPath), true);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to add library: " + rootPath, e);
        } finally {
            lock.unlock();
        }
    }

    public List<CalibreLibrary> listLibraries() {
        lock.lock();
        try {
            List<CalibreLibrary> libraries = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT id, name, root_path, enabled FROM libraries ORDER BY id ASC");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    libraries.add(new CalibreLibrary(
                            rs.getLong("id"),
                            rs.getString("name"),
                            Path.of(rs.getString("root_path")),
                            rs.getInt("enabled") == 1
                    ));
                }
            }
            return libraries;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to list libraries", e);
        } finally {
            lock.unlock();
        }
    }

    public void removeLibrary(long libraryId) {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("DELETE FROM libraries WHERE id = ?")) {
            ps.setLong(1, libraryId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to remove library " + libraryId, e);
        } finally {
            lock.unlock();
        }
    }

    // --- Stable Book Identity (3-step matching resilient to Calibre ID and path changes, collision-safe) ---

    public BookIdentity resolveOrCreateBookIdentity(
            long libraryId,
            long calibreId,
            String normalizedTitle,
            String authorKey,
            BookFormat format,
            String sha256,
            java.util.Set<String> alreadyClaimedUids,
            java.util.Set<Long> liveCalibreIds
    ) {
        lock.lock();
        try {
            // 1. Primary match: library + calibreId + format (skipping any UID already claimed in this scan)
            Optional<BookIdentity> byCalibreId = findIdentityByCalibreId(libraryId, calibreId, format, alreadyClaimedUids);
            if (byCalibreId.isPresent()) {
                BookIdentity existing = byCalibreId.get();
                boolean sameTitle = existing.normalizedTitle().equals(normalizedTitle);
                boolean sameSha = existing.lastSha256() != null && existing.lastSha256().equals(sha256);
                if (sameTitle || sameSha) {
                    return updateIdentity(existing.bookUid(), calibreId, normalizedTitle, authorKey, sha256, existing.sharedEnabled());
                }
            }

            // 2. Content fallback: match an orphaned identity (whose old calibreId is no longer in Calibre)
            //    with identical SHA-256 + format (e.g. re-imported or renamed book with unchanged bytes)
            if (sha256 != null && !sha256.isBlank()) {
                Optional<BookIdentity> bySha = findOrphanedIdentityBySha(
                        libraryId, sha256, format, alreadyClaimedUids, liveCalibreIds);
                if (bySha.isPresent()) {
                    BookIdentity existing = bySha.get();
                    return updateIdentity(existing.bookUid(), calibreId, normalizedTitle, authorKey, sha256, existing.sharedEnabled());
                }
            }

            // 3. Title + format fallback: match ONLY an orphaned identity (whose old calibreId disappeared)
            //    so multiple live books sharing the same title (e.g. "Unknown") never collapse onto one book_uid
            Optional<BookIdentity> byTitle = findOrphanedIdentityByTitle(
                    libraryId, normalizedTitle, authorKey, format, alreadyClaimedUids, liveCalibreIds);
            if (byTitle.isPresent()) {
                BookIdentity existing = byTitle.get();
                return updateIdentity(existing.bookUid(), calibreId, normalizedTitle, authorKey, sha256, existing.sharedEnabled());
            }

            // 4. Brand-new book entry (shared by default per approved design)
            String newUid = UUID.randomUUID().toString();
            Instant now = Instant.now();
            try (PreparedStatement ins = connection.prepareStatement("""
                    INSERT INTO book_identity(
                        book_uid, library_id, calibre_id, normalized_title, author_key, format,
                        last_sha256, shared_enabled, updated_at, version
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?, 1)
                    """)) {
                ins.setString(1, newUid);
                ins.setLong(2, libraryId);
                ins.setLong(3, calibreId);
                ins.setString(4, normalizedTitle);
                ins.setString(5, authorKey);
                ins.setString(6, format.name());
                ins.setString(7, sha256);
                ins.setString(8, now.toString());
                ins.executeUpdate();
            }
            return new BookIdentity(newUid, libraryId, calibreId, normalizedTitle, authorKey, format,
                    sha256, true, 1L, now);
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to resolve book identity", e);
        } finally {
            lock.unlock();
        }
    }

    private Optional<BookIdentity> findIdentityByCalibreId(
            long libraryId,
            long calibreId,
            BookFormat format,
            java.util.Set<String> alreadyClaimedUids
    ) throws SQLException {
        String sql = """
                SELECT book_uid, library_id, calibre_id, normalized_title, author_key, format,
                       last_sha256, shared_enabled, updated_at, version
                FROM book_identity
                WHERE library_id = ? AND calibre_id = ? AND format = ?
                """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setLong(1, libraryId);
            ps.setLong(2, calibreId);
            ps.setString(3, format.name());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BookIdentity candidate = mapIdentity(rs);
                    if (!alreadyClaimedUids.contains(candidate.bookUid())) {
                        return Optional.of(candidate);
                    }
                }
            }
        }
        return Optional.empty();
    }

    private Optional<BookIdentity> findOrphanedIdentityByTitle(
            long libraryId,
            String normalizedTitle,
            String authorKey,
            BookFormat format,
            java.util.Set<String> alreadyClaimedUids,
            java.util.Set<Long> liveCalibreIds
    ) throws SQLException {
        String sql = """
                SELECT book_uid, library_id, calibre_id, normalized_title, author_key, format,
                       last_sha256, shared_enabled, updated_at, version
                FROM book_identity
                WHERE library_id = ? AND normalized_title = ? AND format = ?
                """;
        List<BookIdentity> candidates = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setLong(1, libraryId);
            ps.setString(2, normalizedTitle);
            ps.setString(3, format.name());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BookIdentity candidate = mapIdentity(rs);
                    if (!alreadyClaimedUids.contains(candidate.bookUid())
                            && !liveCalibreIds.contains(candidate.calibreId())) {
                        candidates.add(candidate);
                    }
                }
            }
        }
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        return candidates.stream()
                .filter(c -> c.authorKey().equals(authorKey))
                .findFirst()
                .or(() -> Optional.of(candidates.get(0)));
    }

    private Optional<BookIdentity> findOrphanedIdentityBySha(
            long libraryId,
            String sha256,
            BookFormat format,
            java.util.Set<String> alreadyClaimedUids,
            java.util.Set<Long> liveCalibreIds
    ) throws SQLException {
        String sql = """
                SELECT book_uid, library_id, calibre_id, normalized_title, author_key, format,
                       last_sha256, shared_enabled, updated_at, version
                FROM book_identity
                WHERE library_id = ? AND last_sha256 = ? AND format = ?
                """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setLong(1, libraryId);
            ps.setString(2, sha256);
            ps.setString(3, format.name());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BookIdentity candidate = mapIdentity(rs);
                    if (!alreadyClaimedUids.contains(candidate.bookUid())
                            && !liveCalibreIds.contains(candidate.calibreId())) {
                        return Optional.of(candidate);
                    }
                }
            }
        }
        return Optional.empty();
    }

    private BookIdentity updateIdentity(
            String bookUid,
            long calibreId,
            String normalizedTitle,
            String authorKey,
            String sha256,
            boolean sharedEnabled
    ) throws SQLException {
        Instant now = Instant.now();
        try (PreparedStatement upd = connection.prepareStatement("""
                UPDATE book_identity
                SET calibre_id = ?, normalized_title = ?, author_key = ?, last_sha256 = ?,
                    updated_at = ?, version = version + 1
                WHERE book_uid = ?
                """)) {
            upd.setLong(1, calibreId);
            upd.setString(2, normalizedTitle);
            upd.setString(3, authorKey);
            upd.setString(4, sha256);
            upd.setString(5, now.toString());
            upd.setString(6, bookUid);
            upd.executeUpdate();
        }
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT book_uid, library_id, calibre_id, normalized_title, author_key, format,
                       last_sha256, shared_enabled, updated_at, version
                FROM book_identity WHERE book_uid = ?
                """)) {
            ps.setString(1, bookUid);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return mapIdentity(rs);
            }
        }
    }

    public Optional<BookIdentity> findBookIdentity(String bookUid) {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT book_uid, library_id, calibre_id, normalized_title, author_key, format,
                       last_sha256, shared_enabled, updated_at, version
                FROM book_identity WHERE book_uid = ?
                """)) {
            ps.setString(1, bookUid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapIdentity(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to find book identity " + bookUid, e);
        } finally {
            lock.unlock();
        }
    }

    public void setBookSharedEnabled(String bookUid, boolean enabled) {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("""
                UPDATE book_identity
                SET shared_enabled = ?, updated_at = ?, version = version + 1
                WHERE book_uid = ?
                """)) {
            ps.setInt(1, enabled ? 1 : 0);
            ps.setString(2, Instant.now().toString());
            ps.setString(3, bookUid);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to update shared flag for " + bookUid, e);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Optimistically updates {@code shared_enabled} only if the row still matches {@code expectedVersion}.
     * Returns {@code false} without writing when another thread has already modified the row.
     */
    public boolean setBookSharedEnabledIfUnchanged(String bookUid, boolean enabled, long expectedVersion) {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("""
                UPDATE book_identity
                SET shared_enabled = ?, updated_at = ?, version = version + 1
                WHERE book_uid = ? AND version = ?
                """)) {
            ps.setInt(1, enabled ? 1 : 0);
            ps.setString(2, Instant.now().toString());
            ps.setString(3, bookUid);
            ps.setLong(4, expectedVersion);
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed optimistic update for book " + bookUid, e);
        } finally {
            lock.unlock();
        }
    }

    private BookIdentity mapIdentity(ResultSet rs) throws SQLException {
        String rawUpdated = rs.getString("updated_at");
        return new BookIdentity(
                rs.getString("book_uid"),
                rs.getLong("library_id"),
                rs.getLong("calibre_id"),
                rs.getString("normalized_title"),
                rs.getString("author_key"),
                BookFormat.valueOf(rs.getString("format")),
                rs.getString("last_sha256"),
                rs.getInt("shared_enabled") == 1,
                rs.getLong("version"),
                rawUpdated != null ? Instant.parse(rawUpdated) : Instant.EPOCH
        );
    }

    // --- Client Devices ---

    public ClientDevice upsertClient(String clientId, String deviceName, Instant now) {
        return upsertClient(clientId, deviceName, null, now);
    }

    public ClientDevice upsertClient(String clientId, String deviceName, String deviceModel, Instant now) {
        lock.lock();
        try {
            String safeName = (deviceName == null || deviceName.isBlank()) ? clientId : deviceName.trim();
            String incomingModel = (deviceModel == null || deviceModel.isBlank()) ? null : deviceModel.trim();
            Optional<ClientDevice> existingOpt = findClient(clientId);
            if (existingOpt.isPresent()) {
                ClientDevice existing = existingOpt.get();
                // Do not overwrite newer client state with an older timestamp
                if (existing.lastSeenAt().isAfter(now)) {
                    return existing;
                }
                String effectiveModel = incomingModel != null ? incomingModel : existing.deviceModel();
                long nextVersion = existing.version() + 1;
                try (PreparedStatement upd = connection.prepareStatement("""
                        UPDATE clients
                        SET device_name = ?, device_model = ?, last_seen_at = ?, updated_at = ?, version = version + 1
                        WHERE client_id = ? AND version = ?
                        """)) {
                    upd.setString(1, safeName);
                    upd.setString(2, effectiveModel);
                    upd.setString(3, now.toString());
                    upd.setString(4, now.toString());
                    upd.setString(5, clientId);
                    upd.setLong(6, existing.version());
                    int updated = upd.executeUpdate();
                    if (updated == 0) {
                        return findClient(clientId).orElse(existing);
                    }
                }
                return new ClientDevice(clientId, safeName, effectiveModel, now,
                        existing.forceFullSync(), nextVersion, now);
            } else {
                try (PreparedStatement ins = connection.prepareStatement("""
                        INSERT INTO clients(
                            client_id, device_name, device_model, last_seen_at, force_full_sync, updated_at, version
                        ) VALUES (?, ?, ?, ?, 0, ?, 1)
                        """)) {
                    ins.setString(1, clientId);
                    ins.setString(2, safeName);
                    ins.setString(3, incomingModel);
                    ins.setString(4, now.toString());
                    ins.setString(5, now.toString());
                    ins.executeUpdate();
                }
                return new ClientDevice(clientId, safeName, incomingModel, now, false, 1L, now);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to upsert client " + clientId, e);
        } finally {
            lock.unlock();
        }
    }

    public Optional<ClientDevice> findClient(String clientId) {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT client_id, device_name, device_model, last_seen_at, force_full_sync, updated_at, version
                FROM clients WHERE client_id = ?
                """)) {
            ps.setString(1, clientId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(mapClient(rs));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to find client " + clientId, e);
        } finally {
            lock.unlock();
        }
    }

    public List<ClientDevice> listClients() {
        lock.lock();
        try {
            List<ClientDevice> clients = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement("""
                    SELECT client_id, device_name, device_model, last_seen_at, force_full_sync, updated_at, version
                    FROM clients ORDER BY last_seen_at DESC
                    """);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    clients.add(mapClient(rs));
                }
            }
            return clients;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to list clients", e);
        } finally {
            lock.unlock();
        }
    }

    private ClientDevice mapClient(ResultSet rs) throws SQLException {
        Instant lastSeen = Instant.parse(rs.getString("last_seen_at"));
        String rawUpdated = rs.getString("updated_at");
        return new ClientDevice(
                rs.getString("client_id"),
                rs.getString("device_name"),
                rs.getString("device_model"),
                lastSeen,
                rs.getInt("force_full_sync") == 1,
                rs.getLong("version"),
                rawUpdated != null ? Instant.parse(rawUpdated) : lastSeen
        );
    }

    /**
     * Deletes a client device and all cascading delivery/queue history for that device.
     */
    public boolean deleteClient(String clientId) {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM clients WHERE client_id = ?")) {
            ps.setString(1, clientId);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to delete client " + clientId, e);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns the total number of delivered books recorded for each clientId.
     */
    public java.util.Map<String, Integer> countDeliveriesByClientId() {
        lock.lock();
        try {
            java.util.Map<String, Integer> counts = new java.util.HashMap<>();
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT client_id, COUNT(*) AS cnt FROM client_deliveries GROUP BY client_id");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    counts.put(rs.getString("client_id"), rs.getInt("cnt"));
                }
            }
            return counts;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to count deliveries by clientId", e);
        } finally {
            lock.unlock();
        }
    }

    public void setForceFullSync(String clientId, boolean force) {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("""
                UPDATE clients
                SET force_full_sync = ?, updated_at = ?, version = version + 1
                WHERE client_id = ?
                """)) {
            ps.setInt(1, force ? 1 : 0);
            ps.setString(2, Instant.now().toString());
            ps.setString(3, clientId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to update forceFullSync for " + clientId, e);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Optimistically updates {@code force_full_sync} only when the client's row still matches
     * {@code expectedVersion}. Prevents a finishing sync from clearing a newer force-sync request.
     */
    public boolean setForceFullSyncIfUnchanged(String clientId, boolean force, long expectedVersion) {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("""
                UPDATE clients
                SET force_full_sync = ?, updated_at = ?, version = version + 1
                WHERE client_id = ? AND version = ?
                """)) {
            ps.setInt(1, force ? 1 : 0);
            ps.setString(2, Instant.now().toString());
            ps.setString(3, clientId);
            ps.setLong(4, expectedVersion);
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed optimistic forceFullSync update for " + clientId, e);
        } finally {
            lock.unlock();
        }
    }

    // --- Delivery Records ---

    public Optional<DeliveryRecord> findDelivery(String clientId, String bookUid, String normalizedTitle, BookFormat format) {
        lock.lock();
        try {
            // Stable book_uid already preserves identity across Calibre ID / path changes,
            // so matching strictly by (client_id, book_uid) prevents distinct books sharing
            // the same title (e.g. "Unknown") from cross-matching each other's deliveries.
            try (PreparedStatement ps = connection.prepareStatement("""
                    SELECT * FROM client_deliveries WHERE client_id = ? AND book_uid = ? LIMIT 1
                    """)) {
                ps.setString(1, clientId);
                ps.setString(2, bookUid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Optional.of(mapDelivery(rs));
                    }
                }
            }
            return Optional.empty();
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to find delivery record", e);
        } finally {
            lock.unlock();
        }
    }

    public List<DeliveryRecord> listDeliveriesForClient(String clientId) {
        lock.lock();
        try {
            List<DeliveryRecord> records = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT * FROM client_deliveries WHERE client_id = ? ORDER BY shared_at DESC")) {
                ps.setString(1, clientId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        records.add(mapDelivery(rs));
                    }
                }
            }
            return records;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to list deliveries for " + clientId, e);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Records a delivered book using timestamp-guarded upsert: an older {@code sharedAt} value
     * will never overwrite a newer delivery row, and every accepted write bumps {@code version}
     * and {@code updated_at}. Returns {@code true} if the row was inserted or updated.
     */
    public boolean recordDelivery(
            String clientId,
            String bookUid,
            long libraryId,
            long calibreId,
            String normalizedTitle,
            BookFormat format,
            String targetFileName,
            String sha256,
            String metadataSha256,
            long fileMtimeEpochMs,
            Instant calibreLastModified,
            Instant sharedAt
    ) {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT INTO client_deliveries(
                    client_id, book_uid, library_id, calibre_id, normalized_title, format,
                    target_file_name, sha256, metadata_sha256, file_mtime_epoch_ms, calibre_last_modified,
                    shared_at, updated_at, version
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1)
                ON CONFLICT(client_id, book_uid) DO UPDATE SET
                    library_id = excluded.library_id,
                    calibre_id = excluded.calibre_id,
                    normalized_title = excluded.normalized_title,
                    format = excluded.format,
                    target_file_name = excluded.target_file_name,
                    sha256 = excluded.sha256,
                    metadata_sha256 = excluded.metadata_sha256,
                    file_mtime_epoch_ms = excluded.file_mtime_epoch_ms,
                    calibre_last_modified = excluded.calibre_last_modified,
                    shared_at = excluded.shared_at,
                    updated_at = excluded.updated_at,
                    version = client_deliveries.version + 1
                WHERE excluded.shared_at >= client_deliveries.shared_at
                """)) {
            String nowIso = Instant.now().toString();
            ps.setString(1, clientId);
            ps.setString(2, bookUid);
            ps.setLong(3, libraryId);
            ps.setLong(4, calibreId);
            ps.setString(5, normalizedTitle);
            ps.setString(6, format.name());
            ps.setString(7, targetFileName);
            ps.setString(8, sha256);
            ps.setString(9, metadataSha256);
            ps.setLong(10, fileMtimeEpochMs);
            ps.setString(11, calibreLastModified != null ? calibreLastModified.toString() : null);
            ps.setString(12, sharedAt.toString());
            ps.setString(13, nowIso);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to record delivery for " + clientId + " / " + bookUid, e);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Optimistically updates an existing delivery row ONLY if both its {@code version} and
     * {@code updated_at} (when present) still match the caller's snapshot.
     * If another thread has already updated the row, returns {@code false} without writing.
     */
    public boolean updateDeliveryIfUnchanged(
            DeliveryRecord expected,
            long libraryId,
            long calibreId,
            String normalizedTitle,
            BookFormat format,
            String targetFileName,
            String sha256,
            String metadataSha256,
            long fileMtimeEpochMs,
            Instant calibreLastModified,
            Instant sharedAt
    ) {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("""
                UPDATE client_deliveries
                SET library_id = ?, calibre_id = ?, normalized_title = ?, format = ?,
                    target_file_name = ?, sha256 = ?, metadata_sha256 = ?,
                    file_mtime_epoch_ms = ?, calibre_last_modified = ?, shared_at = ?,
                    updated_at = ?, version = version + 1
                WHERE client_id = ? AND book_uid = ? AND version = ?
                  AND (updated_at IS NULL OR updated_at = ?)
                """)) {
            String nowIso = Instant.now().toString();
            ps.setLong(1, libraryId);
            ps.setLong(2, calibreId);
            ps.setString(3, normalizedTitle);
            ps.setString(4, format.name());
            ps.setString(5, targetFileName);
            ps.setString(6, sha256);
            ps.setString(7, metadataSha256);
            ps.setLong(8, fileMtimeEpochMs);
            ps.setString(9, calibreLastModified != null ? calibreLastModified.toString() : null);
            ps.setString(10, sharedAt.toString());
            ps.setString(11, nowIso);
            ps.setString(12, expected.clientId());
            ps.setString(13, expected.bookUid());
            ps.setLong(14, expected.version());
            ps.setString(15, expected.updatedAt().toString());
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed optimistic delivery update for "
                    + expected.clientId() + " / " + expected.bookUid(), e);
        } finally {
            lock.unlock();
        }
    }

    public void clearDelivery(String clientId, String bookUid) {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM client_deliveries WHERE client_id = ? AND book_uid = ?")) {
            ps.setString(1, clientId);
            ps.setString(2, bookUid);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to clear delivery", e);
        } finally {
            lock.unlock();
        }
    }

    // --- Per-Client Book Resend / Share Queue ---

    public void queueBookForClient(String clientId, String bookUid, Instant queuedAt) {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT INTO client_book_resend(client_id, book_uid, queued_at)
                VALUES (?, ?, ?)
                ON CONFLICT(client_id, book_uid) DO UPDATE SET queued_at = excluded.queued_at
                """)) {
            ps.setString(1, clientId);
            ps.setString(2, bookUid);
            ps.setString(3, queuedAt.toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to queue book " + bookUid + " for client " + clientId, e);
        } finally {
            lock.unlock();
        }
    }

    public void clearQueuedBookForClient(String clientId, String bookUid) {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM client_book_resend WHERE client_id = ? AND book_uid = ?")) {
            ps.setString(1, clientId);
            ps.setString(2, bookUid);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to clear queued book", e);
        } finally {
            lock.unlock();
        }
    }

    public java.util.Set<String> listQueuedBookUidsForClient(String clientId) {
        lock.lock();
        try {
            java.util.Set<String> queued = new java.util.HashSet<>();
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT book_uid FROM client_book_resend WHERE client_id = ?")) {
                ps.setString(1, clientId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        queued.add(rs.getString("book_uid"));
                    }
                }
            }
            return queued;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to list queued books for " + clientId, e);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns the number of distinct client devices to which each bookUid has ever been delivered.
     */
    public java.util.Map<String, Integer> countDeliveredClientsByBookUid() {
        lock.lock();
        try {
            java.util.Map<String, Integer> counts = new java.util.HashMap<>();
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT book_uid, COUNT(DISTINCT client_id) AS cnt FROM client_deliveries GROUP BY book_uid");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    counts.put(rs.getString("book_uid"), rs.getInt("cnt"));
                }
            }
            return counts;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to count deliveries by bookUid", e);
        } finally {
            lock.unlock();
        }
    }

    private DeliveryRecord mapDelivery(ResultSet rs) throws SQLException {
        String rawCalMod = rs.getString("calibre_last_modified");
        Instant sharedAt = Instant.parse(rs.getString("shared_at"));
        String rawUpdated = rs.getString("updated_at");
        return new DeliveryRecord(
                rs.getLong("id"),
                rs.getString("client_id"),
                rs.getString("book_uid"),
                rs.getLong("library_id"),
                rs.getLong("calibre_id"),
                rs.getString("normalized_title"),
                BookFormat.valueOf(rs.getString("format")),
                rs.getString("target_file_name"),
                rs.getString("sha256"),
                rs.getString("metadata_sha256"),
                rs.getLong("file_mtime_epoch_ms"),
                rawCalMod != null ? Instant.parse(rawCalMod) : null,
                sharedAt,
                rs.getLong("version"),
                rawUpdated != null ? Instant.parse(rawUpdated) : sharedAt
        );
    }

    public Path getDbPath() {
        return dbPath;
    }

    @Override
    public void close() {
        lock.lock();
        try {
            if (connection != null && !connection.isClosed()) {
                connection.close();
            }
        } catch (SQLException ignored) {
        } finally {
            lock.unlock();
        }
    }
}
