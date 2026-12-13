# ShareCalibreBooks Workspace

A two-part system for sharing Calibre e-book libraries over local Wi-Fi to Android devices — **strictly read-only toward Calibre's `metadata.db` and book files**.

---

## Project Structure

| Directory | Description | Documentation |
|---|---|---|
| [`sharercalibrebooks/`](./sharercalibrebooks) | **Java 21 + JavaFX 21 + Javalin** desktop application & embedded HTTP server (virtual threads, JPMS, read-only Calibre + dedicated SQLite `share_state.db`, FI/EN GUI) | [sharercalibrebooks/README.md](./sharercalibrebooks/README.md) |
| [`receivecalibrebooks/`](./receivecalibrebooks) | **Flutter (Dart + Kotlin)** Android client for downloading shared books into `/Books` or an Android SAF folder (`.tmp` + SHA-256 + `calibre_metadata.json`, FI/EN GUI) | [receivecalibrebooks/README.md](./receivecalibrebooks/README.md) |

---

## Core Principles

* **Calibre is 100% read-only:** The server always opens Calibre's `metadata.db` in `mode=ro` and never modifies, moves, or writes to Calibre's database or book files (`.epub`, `.pdf`, `.mobi`).
* **One-way sharing (Server → Client):** Annotations or edits made by an external reader app on the Android device are never written back to the server or Calibre.
* **One-time rotating 6-digit PIN:** The server generates a fresh random 6-digit PIN for each sync session. The PIN is passed only in the HTTP request path (`/api/v1/pin/{pin}/...`), never as a query parameter or in the saved base URL.
* **Single-device transfer lock & inactivity timeout:** Only one device can sync at a time (`409 Conflict` / `SYNC_IN_PROGRESS` for concurrent attempts). If a client stalls or disconnects mid-transfer, a 3-minute sliding inactivity timeout (`SYNC_TIMED_OUT`) automatically releases the lock and rotates the PIN.
* **Format priority:** When multiple formats exist for the same book title, the server exports one format in priority order: `PDF > EPUB > MOBI`.
* **Bilingual UI & Help (FI / EN):** Both applications support Finnish (default) and English, including built-in user guides.

---

## HTTP Sync Protocol (API v1)

Two-phase pull protocol (JSON manifest → per-book binary stream → per-book SHA-256 verification & acknowledgment):

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/health` | Lightweight connectivity check (no PIN required) |
| `POST` | `/api/v1/pin/{pin}/clients/{clientId}/sync` | Phase 1: verifies PIN, claims the single-device sync lock, registers `deviceModel`, checks client `localFiles` inventory, and returns the JSON manifest (`NEW`, `UPDATED`, `FORCED`, `METADATA_UPDATED`) |
| `GET` | `/api/v1/pin/{pin}/books/{bookUid}/download` | Phase 2: streams a single book file (`Content-Length`, `X-File-Sha256`, compression disabled) |
| `POST` | `/api/v1/pin/{pin}/clients/{clientId}/ack` | Acknowledges a single book delivery after SHA-256 verification |
| `POST` | `/api/v1/pin/{pin}/clients/{clientId}/sync/complete` | Completes the sync session, releases the lock, and rotates the PIN immediately |

---

## Metadata File for External Reader Apps (`/Books/calibre_metadata.json`)

The server reads full metadata from Calibre's `metadata.db` (`title`, `authors`, `series`, `seriesIndex`, `tags`, `description`, `publisher`, `languages`, `pubDate`, `identifiers`, `rating`, `hasCover`, `calibreUuid`) and computes a `metadataSha256` digest.

* **Metadata-only updates (`METADATA_UPDATED`):** If only Calibre metadata changes while the book file and filename remain identical, the sync updates metadata without re-downloading the book file.
* **Centralized catalog:** `ReceiveCalibreBooks` writes a single **`calibre_metadata.json`** file into the destination folder (`/Books` or selected SAF directory), indexed by `booksByFileName[fileName]`, for external reader apps to consume.
* **Reference schema:** See [`calibre_metadata.example.json`](./calibre_metadata.example.json).

---

## Quick Start & Testing

### 1. JavaFX Server (`sharercalibrebooks/`)
```bash
cd sharercalibrebooks
./mvnw test
./mvnw clean javafx:run
```

### 2. Flutter Android Client (`receivecalibrebooks/`)
```bash
cd receivecalibrebooks
flutter analyze
flutter test
flutter run
```

### 3. End-to-End Testing (Server ↔ Android)
* **Android emulator:** connect to `10.0.2.2:8080`.
* **Physical Android device via USB:** run `adb reverse tcp:8080 tcp:8080` on the host and connect to `127.0.0.1:8080`.
* **Local Wi-Fi:** use the LAN IP address displayed in the JavaFX server top bar (e.g., `192.168.x.x:8080`).
* **Inspect synced files on device:** `adb shell ls -la /sdcard/Books`
