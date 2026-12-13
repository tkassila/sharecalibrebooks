# ShareCalibreBooks (JavaFX + Javalin Server)

Desktop GUI and embedded HTTP server for sharing Calibre e-book libraries over local Wi-Fi to the [`receivecalibrebooks`](../receivecalibrebooks/README.md) Android client.

---

## Features

* **Java 21 + JavaFX 21 + Javalin 6.7.0 (Virtual Threads):** Modular JPMS application (`module-info.java`) where the HTTP server and sync engine are decoupled from the JavaFX UI for headless testing (`app.start(0)`). GZIP compression is disabled so `Content-Length` matches exact byte counts.
* **Strictly read-only Calibre access:** Opens Calibre's `metadata.db` in `mode=ro` and never modifies, moves, or writes to Calibre's database or book files (`.epub`, `.pdf`, `.mobi`).
* **Full Calibre metadata & format priority:** Reads `title`, `authors`, `series`, `seriesIndex`, `tags`, `description`, `publisher`, `languages`, `pubDate`, `identifiers`, `rating`, `hasCover`, and `calibreUuid`, computing `metadataSha256` for metadata-only updates (`METADATA_UPDATED`). Exports one format per title in priority order: `PDF > EPUB > MOBI` (`PreferredFormatSelector`).
* **Dedicated sharing database (`share_state.db`):** Stores configured libraries, stable `book_uid` identities (resilient to Calibre ID and path changes via `title` + `format` + `sha256` fallback), sharing flags, device records (`clientId`, `deviceModel`), delivery history, per-device resend queue (`client_book_resend`), optimistic locking (`version`, `updated_at`), and SQLite `busy_timeout = 5000`.
* **One-time rotating 6-digit PIN:** Automatically rotates after each sync session or manually via **New PIN** (which also aborts active transfers and clears the session device list). Passed only in the HTTP path.
* **Single-device transfer lock & inactivity timeout:** Prevents concurrent syncs (`409 Conflict` / `SYNC_IN_PROGRESS`), locks UI edits during active transfers (keeping **New PIN** and **Stop Server** available as emergency aborts), and automatically releases the lock + rotates the PIN after 3 minutes of inactivity (`SYNC_TIMED_OUT`).
* **Single-view FI/EN GUI:**
  * Multi-library management + **All libraries** filter and non-blocking scan dialog.
  * Row and status column indicators (`● New`, `▲ Outdated`, `↻ Queued`, `✓ <timestamp>`, `— Excluded`, `⬇ Transferring...`), global/per-device `Share status` filters, and top-bar summary counters.
  * Real-time transfer progress bar (`ProgressBar` + `✓`/`✖` counters), session-scoped active device selector, **Force Update All for Device**, **Share Selected Book to This Device**, **Device Book Status...** (`DeviceHistoryDialog`), **Open Log** (`LogViewerDialog`), and built-in bilingual user guide (**Help** / **Ohje**).

---

## Data Locations

* **Configuration:** `~/.config/sharercalibrebooks/config.json` (or `$XDG_CONFIG_HOME/sharercalibrebooks/`)
* **Server sharing database:** `~/.local/share/sharercalibrebooks/share_state.db` (or `$XDG_DATA_HOME/sharercalibrebooks/`)
* **Calibre libraries:** read-only (`metadata.db` + `.epub`/`.pdf`/`.mobi`)

---

## Package Layout

```text
src/main/java/com/metait/sharercalibrebooks/
├── ShareCalibreBooksApplication.java   # JavaFX lifecycle and graceful shutdown
├── Launcher.java                       # Application entry point
├── config/                             # AppConfig, AppConfigStore
├── i18n/                               # I18n (FI default / EN) + help_*.txt loader
├── model/                              # BookEntry, BookFormat, BookSyncState, ShareStatusFilter,
│                                       # ClientDevice, DeliveryRecord, SyncReason, API DTOs
├── repository/                         # CalibreReadOnlyRepository (mode=ro), ShareStateRepository (SQLite)
├── service/                            # CatalogService, SyncDecisionService, PinSessionManager,
│                                       # BookSyncStateResolver, PreferredFormatSelector,
│                                       # FileHashService, FilenameSanitizer
├── server/                             # BookHttpServer (Javalin virtual threads), ServerEvent,
│                                       # NetworkAddressResolver
└── ui/                                 # MainViewController, BookTableRow, BookSyncUiSupport,
                                        # DeviceHistoryDialog, LogViewerDialog
```

---

## Build, Run & Test

```bash
# Run all automated tests (read-only test Calibre library + headless HTTP & repository tests)
./mvnw test

# Launch the JavaFX desktop application and HTTP server
./mvnw clean javafx:run
```
