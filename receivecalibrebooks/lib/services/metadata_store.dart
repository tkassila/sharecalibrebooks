import 'dart:convert';
import 'dart:io';

import 'package:path/path.dart' as p;
import 'package:path_provider/path_provider.dart';

import '../models/sync_models.dart';

/// Persists book metadata and sync timestamps inside the app's own private directory
/// so the /Books folder stays clean for external e-book reader apps.
class MetadataStore {
  MetadataStore({Future<Directory> Function()? directoryProvider})
      : _directoryProvider =
            directoryProvider ?? getApplicationSupportDirectory;

  static const String _fileName = 'synced_books_metadata.json';
  static const String externalCatalogFileName = 'calibre_metadata.json';
  static const int externalCatalogSchemaVersion = 1;

  final Future<Directory> Function() _directoryProvider;

  DateTime? _lastSyncAt;
  final Map<String, SyncedBookMetadata> _booksByUid = {};

  DateTime? get lastSyncAt => _lastSyncAt;

  List<SyncedBookMetadata> get books {
    final list = _booksByUid.values.toList();
    list.sort((a, b) => b.syncedAt.compareTo(a.syncedAt));
    return list;
  }

  Future<Directory> getAppPrivateDirectory() async {
    final dir = await _directoryProvider();
    if (!await dir.exists()) {
      await dir.create(recursive: true);
    }
    return dir;
  }

  Future<void> load() async {
    final file = await _metadataFile();
    if (!await file.exists()) {
      return;
    }
    try {
      final raw = await file.readAsString();
      final decoded = jsonDecode(raw) as Map<String, dynamic>;
      _lastSyncAt = decoded['lastSyncAt'] != null
          ? DateTime.tryParse(decoded['lastSyncAt'] as String)
          : null;
      _booksByUid.clear();
      final rawBooks = (decoded['books'] as List<dynamic>?) ?? const [];
      for (final entry in rawBooks) {
        final item = SyncedBookMetadata.fromJson(entry as Map<String, dynamic>);
        _booksByUid[item.bookUid] = item;
      }
    } catch (_) {
      // Recover gracefully if metadata file was corrupted
      _booksByUid.clear();
    }
  }

  Future<void> upsertBook(SyncedBookMetadata metadata) async {
    _booksByUid[metadata.bookUid] = metadata;
    _lastSyncAt = metadata.syncedAt;
    await _persist();
  }

  Future<void> updateLastSyncAt(DateTime timestamp) async {
    _lastSyncAt = timestamp;
    await _persist();
  }

  List<ClientLocalFile> toClientLocalFiles({Set<String>? existingLowerFileNames}) {
    return _booksByUid.values
        .where((b) =>
            existingLowerFileNames == null ||
            existingLowerFileNames.contains(b.targetFileName.toLowerCase()))
        .map(
          (b) => ClientLocalFile(
            fileName: b.targetFileName,
            fileSize: b.fileSize,
            sha256: b.sha256,
          ),
        )
        .toList();
  }

  /// Removes metadata entries for books whose files were deleted from /Books (or SAF).
  /// Returns the number of pruned entries.
  Future<int> pruneMissingFiles(Set<String> existingLowerFileNames) async {
    final staleUids = _booksByUid.entries
        .where(
          (e) => !existingLowerFileNames
              .contains(e.value.targetFileName.toLowerCase()),
        )
        .map((e) => e.key)
        .toList();
    if (staleUids.isEmpty) {
      return 0;
    }
    for (final uid in staleUids) {
      _booksByUid.remove(uid);
    }
    await _persist();
    return staleUids.length;
  }

  /// Builds the centralized /Books/calibre_metadata.json document indexed by target fileName
  /// so external e-book reader apps can look up any book's Calibre metadata in O(1).
  String buildExternalCatalogJson({DateTime? updatedAt}) {
    final sorted = _booksByUid.values.toList()
      ..sort(
        (a, b) => a.targetFileName
            .toLowerCase()
            .compareTo(b.targetFileName.toLowerCase()),
      );
    final booksByFileName = <String, dynamic>{};
    for (final book in sorted) {
      if (book.targetFileName.isNotEmpty) {
        booksByFileName[book.targetFileName] = book.toExternalCatalogEntry();
      }
    }
    final payload = {
      'schemaVersion': externalCatalogSchemaVersion,
      'generatedBy': 'ReceiveCalibreBooks',
      'updatedAt': (updatedAt ?? DateTime.now().toUtc()).toUtc().toIso8601String(),
      'bookCount': booksByFileName.length,
      'booksByFileName': booksByFileName,
    };
    return const JsonEncoder.withIndent('  ').convert(payload);
  }

  Future<void> _persist() async {
    final file = await _metadataFile();
    final tmp = File('${file.path}.tmp');
    final payload = {
      'lastSyncAt': _lastSyncAt?.toIso8601String(),
      'books': books.map((b) => b.toJson()).toList(),
    };
    await tmp.writeAsString(const JsonEncoder.withIndent('  ').convert(payload));
    await tmp.rename(file.path);
  }

  Future<File> _metadataFile() async {
    final dir = await getAppPrivateDirectory();
    return File(p.join(dir.path, _fileName));
  }
}
