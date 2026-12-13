# ReceiveCalibreBooks (Flutter Android Client)

Flutter Android client for downloading shared `.epub`, `.pdf`, and `.mobi` e-books from the [`sharercalibrebooks`](../sharercalibrebooks/README.md) JavaFX HTTP server over local Wi-Fi into `/Books` or an Android SAF folder for use with an external reader app.

Javafx http server and this application are sending and receiving a metadata file, which only is used with fepubreader application of owner tkassila. This is because is happend that Calibre application has better meta data per ebook than inside of curent ebook file. That is one reason for prefer my own metadata for reading and fepubreader ensteaf of anothers.

## Features

* **No background service:** Syncing runs only from the app UI (connectivity check on startup + manual sync with a one-time PIN).
* **One-time 6-digit PIN:** Entered per sync session; passed only in the HTTP path (`/api/v1/pin/{pin}/...`) and never saved in the server address settings.
* **Device model identification:** Automatically sends `deviceModel` (e.g., `Samsung SM-S918B (Android 14)`) during sync so the server UI displays a readable device name.
* **Two Android storage modes (Kotlin `MethodChannel`):**
  1. **Direct `/Books` folder** (`/storage/emulated/0/Books`): uses `MANAGE_EXTERNAL_STORAGE` on Android 11+ and `WRITE_EXTERNAL_STORAGE` on Android ≤ 10.
  2. **Android SAF folder picker** (`ACTION_OPEN_DOCUMENT_TREE`): works on all Android versions (including SD cards) with persistent directory permission.
* **Safe, corruption-free downloads & inventory check:**
  * Scans the actual destination folder before each sync (`localFiles`) so books deleted from `/Books` or SAF are automatically re-downloaded on the next sync.
  * Streams each book to a temporary `.tmp` file (`Accept-Encoding: identity`), verifies `SHA-256`, commits atomically to the destination folder, and sends a per-book `ACK`.
  * Supports **Stop Sync** mid-transfer and resume counters on subsequent runs.
* **Metadata files:**
  * Internal sync state is stored in the app's private directory (`synced_books_metadata.json`).
  * A centralized **`calibre_metadata.json`** catalog (indexed by `booksByFileName[fileName]`) is atomically written to `/Books` (or the selected SAF folder) for external e-book reader apps; see [`../calibre_metadata.example.json`](../calibre_metadata.example.json).
  * Supports `METADATA_UPDATED` responses to refresh metadata without re-downloading unchanged book files.
* **Bilingual UI (FI / EN), Log Viewer & Built-in Help:** Finnish (default) and English, switchable from the top bar or settings, plus **Open Log** and a built-in user guide (`?` icon).

---

## Project Layout

```text
lib/
├── main.dart, app.dart                 # Startup and Material 3 theme
├── l10n/app_strings.dart               # Finnish (default) & English strings and user guide
├── models/                             # AppSettings, SyncModels (SyncBookItem, SyncResponse, etc.)
├── services/
│   ├── settings_repository.dart        # SharedPreferences + persistent device UUID (clientId)
│   ├── metadata_store.dart             # Private synced_books_metadata.json + calibre_metadata.json builder
│   ├── book_storage_service.dart       # Direct /Books + Android SAF MethodChannel bridge
│   ├── server_api_client.dart          # Two-phase HTTP client (PIN in path only)
│   └── sync_engine.dart                # Inventory -> .tmp -> SHA-256 -> commit -> ACK -> complete
└── ui/                                 # SyncController, HomeScreen, SettingsScreen, HelpScreen

android/app/src/main/
├── kotlin/com/metait/receivecalibrebooks/MainActivity.kt   # /Books permissions, SAF I/O, deviceModel
├── res/xml/network_security_config.xml                     # Local network HTTP access
└── AndroidManifest.xml
```

---

## Analyze, Test & Run

```bash
# Static analysis
flutter analyze

# Unit, sync, and widget tests
flutter test

# Run on an Android device or emulator
flutter run

# Build debug APK
flutter build apk --debug
```

### Connecting to the JavaFX Server
* **Wi-Fi:** Enter your computer's LAN IP (e.g., `192.168.1.50`) and port (`8080`) in Settings.
* **Android emulator:** Use host `10.0.2.2` and port `8080`.
* **USB device:** Run `adb reverse tcp:8080 tcp:8080` on the host, then use `127.0.0.1` and port `8080` in the client.
* **Verify saved files:** `adb shell ls -la /sdcard/Books`
