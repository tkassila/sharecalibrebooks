import 'dart:convert';
import 'dart:io';

import 'package:path/path.dart' as p;

import '../models/app_settings.dart';
import '../models/sync_models.dart';
import 'book_storage_service.dart';
import 'metadata_store.dart';
import 'server_api_client.dart';

/// Orchestrates the 2-phase sync protocol:
/// 1) Request JSON manifest with one-time PIN in path
/// 2) For each item:
///    - If reason == METADATA_UPDATED: update local metadata without re-downloading the book binary
///    - Otherwise: stream to .tmp -> verify SHA-256 -> commit to /Books or SAF -> update metadata
///    - Send per-book ACK
/// 3) Atomically write /Books/calibre_metadata.json (centralized catalog for external reader apps)
/// 4) Complete session so server rotates PIN immediately.
class SyncEngine {
  SyncEngine({
    required this.apiClient,
    required this.storageService,
    required this.metadataStore,
    this.appVersion = '1.0.0',
  });

  static const int _catalogFlushInterval = 10;

  final ServerApiClient apiClient;
  final BookStorageService storageService;
  final MetadataStore metadataStore;
  final String appVersion;

  Future<SyncResult> synchronize({
    required AppSettings settings,
    required String oneTimePin,
    void Function(SyncProgress progress)? onProgress,
    void Function(String message)? onLog,
    bool Function()? isCancelled,
  }) async {
    final pin = oneTimePin.trim();

    // Scan actual files physically present in /Books (or SAF) before syncing so any
    // deleted/missing books are always re-downloaded instead of treated as metadata-only.
    final existingFiles = await storageService.listExistingFileNames(settings);
    final existingLowerNames = existingFiles.map((n) => n.toLowerCase()).toSet();
    final prunedCount = await metadataStore.pruneMissingFiles(existingLowerNames);
    if (prunedCount > 0) {
      onLog?.call(
        'Detected $prunedCount deleted book(s) missing from destination folder; requesting re-download.',
      );
    }

    final syncResponse = await apiClient.requestSync(
      host: settings.serverHost,
      port: settings.serverPort,
      pin: pin,
      clientId: settings.clientId,
      deviceName: settings.deviceName,
      deviceModel: settings.deviceModel,
      appVersion: appVersion,
      lastSyncAt: metadataStore.lastSyncAt,
      localFiles: metadataStore.toClientLocalFiles(
        existingLowerFileNames: existingLowerNames,
      ),
      inventoryVerified: true,
      existingFileNames: existingFiles.toList(),
    );

    final items = syncResponse.items;
    final alreadyDelivered = syncResponse.alreadyDeliveredCount;
    final totalShared = syncResponse.totalSharedCount;

    if (alreadyDelivered > 0) {
      onLog?.call(
        'Manifest received: ${items.length} remaining ($alreadyDelivered / $totalShared already delivered)',
      );
    } else {
      onLog?.call('Manifest received: ${items.length} book(s)');
    }

    final stagingDir = await storageService.getStagingDirectory();
    if (items.isEmpty) {
      if (prunedCount > 0) {
        await _writeExternalMetadataCatalog(settings, stagingDir, onLog);
      }
      await metadataStore.updateLastSyncAt(DateTime.now().toUtc());
      return SyncResult(
        totalOffered: 0,
        downloadedCount: 0,
        failedCount: 0,
        errors: const [],
        alreadyDeliveredCount: alreadyDelivered,
        totalSharedCount: totalShared,
      );
    }

    var downloaded = 0;
    var metadataOnlyUpdated = 0;
    var failed = 0;
    var cancelled = false;
    var catalogDirty = prunedCount > 0;
    var unsavedCatalogUpdates = 0;
    String? lastError;
    final errors = <String>[];

    try {
      for (var i = 0; i < items.length; i++) {
        if (isCancelled?.call() ?? false) {
          cancelled = true;
          onLog?.call('Sync cancelled by user ($downloaded saved before stop).');
          break;
        }

        final item = items[i];
        onProgress?.call(
          SyncProgress(
            currentIndex: i + 1,
            totalCount: items.length,
            currentFileName: item.targetFileName,
            alreadyDeliveredCount: alreadyDelivered,
            totalSharedCount: totalShared,
            downloadedCount: downloaded + metadataOnlyUpdated,
            failedCount: failed,
            lastError: lastError,
          ),
        );

        // Fast path: only Calibre metadata changed AND the book file genuinely exists in /Books (or SAF).
        // If the book file is missing on disk, fall through and download the full binary file!
        final bool fileExistsOnDisk =
            existingLowerNames.contains(item.targetFileName.toLowerCase());
        if (item.isMetadataOnlyUpdate && fileExistsOnDisk) {
          try {
            await metadataStore.upsertBook(
              SyncedBookMetadata.fromSyncItem(item, DateTime.now().toUtc()),
            );
            catalogDirty = true;
            unsavedCatalogUpdates++;

            await apiClient.sendAck(
              host: settings.serverHost,
              port: settings.serverPort,
              pin: pin,
              clientId: settings.clientId,
              syncId: syncResponse.syncId,
              bookUid: item.bookUid,
              format: item.format,
              sha256Hex: item.sha256,
              metadataSha256: item.metadataSha256,
              ok: true,
            );
            metadataOnlyUpdated++;
            onLog?.call('Metadata updated: ${item.targetFileName}');

            if (unsavedCatalogUpdates >= _catalogFlushInterval) {
              await _writeExternalMetadataCatalog(settings, stagingDir, onLog);
              catalogDirty = false;
              unsavedCatalogUpdates = 0;
            }
          } catch (e) {
            final msg = '${item.targetFileName} (metadata): $e';
            lastError = msg;
            errors.add(msg);
            failed++;
            onLog?.call('ERROR: $msg');
            if (e is InvalidPinException) {
              rethrow;
            }
          }
          continue;
        }

        final tempFile = File(
          p.join(
            stagingDir.path,
            '${item.bookUid}_${DateTime.now().microsecondsSinceEpoch}.tmp',
          ),
        );

        try {
          final result = await apiClient.downloadBookToTempFile(
            host: settings.serverHost,
            port: settings.serverPort,
            downloadPath: item.downloadPath,
            tempFile: tempFile,
          );

          // Strict integrity verification before touching destination folder
          if (result.actualSha256.toLowerCase() != item.sha256.toLowerCase()) {
            if (await tempFile.exists()) {
              await tempFile.delete();
            }
            final msg =
                'Checksum mismatch for ${item.targetFileName}: expected ${item.sha256}, got ${result.actualSha256}';
            lastError = msg;
            errors.add(msg);
            failed++;
            onLog?.call('ERROR: $msg');
            await _safeSendFailedAck(settings, pin, syncResponse.syncId, item, msg);
            continue;
          }

          await storageService.commitVerifiedFile(
            settings: settings,
            verifiedTempFile: tempFile,
            targetFileName: item.targetFileName,
            mimeType: _mimeTypeForFormat(item.format),
          );
          existingLowerNames.add(item.targetFileName.toLowerCase());

          await metadataStore.upsertBook(
            SyncedBookMetadata.fromSyncItem(item, DateTime.now().toUtc()),
          );
          catalogDirty = true;
          unsavedCatalogUpdates++;

          await apiClient.sendAck(
            host: settings.serverHost,
            port: settings.serverPort,
            pin: pin,
            clientId: settings.clientId,
            syncId: syncResponse.syncId,
            bookUid: item.bookUid,
            format: item.format,
            sha256Hex: result.actualSha256,
            metadataSha256: item.metadataSha256,
            ok: true,
          );

          downloaded++;
          onLog?.call('Saved: ${item.targetFileName}');

          if (unsavedCatalogUpdates >= _catalogFlushInterval) {
            await _writeExternalMetadataCatalog(settings, stagingDir, onLog);
            catalogDirty = false;
            unsavedCatalogUpdates = 0;
          }
        } catch (e) {
          if (await tempFile.exists()) {
            await tempFile.delete();
          }
          final msg = '${item.targetFileName}: $e';
          lastError = msg;
          errors.add(msg);
          failed++;
          onLog?.call('ERROR: $msg');
          if (e is InvalidPinException) {
            rethrow;
          }
        }
      }
    } finally {
      // Flush centralized /Books/calibre_metadata.json whenever any book or metadata changed
      if (catalogDirty) {
        try {
          await _writeExternalMetadataCatalog(settings, stagingDir, onLog);
        } catch (e) {
          onLog?.call('ERROR writing ${MetadataStore.externalCatalogFileName}: $e');
        }
      }
      if (!syncResponse.pinRotated) {
        try {
          await apiClient.completeSync(
            host: settings.serverHost,
            port: settings.serverPort,
            pin: pin,
            clientId: settings.clientId,
            syncId: syncResponse.syncId,
          );
        } catch (_) {
          // Best-effort completion call
        }
      }
    }

    return SyncResult(
      totalOffered: items.length,
      downloadedCount: downloaded,
      failedCount: failed,
      errors: errors,
      metadataOnlyUpdatedCount: metadataOnlyUpdated,
      alreadyDeliveredCount: alreadyDelivered,
      totalSharedCount: totalShared,
      cancelled: cancelled,
    );
  }

  Future<void> _writeExternalMetadataCatalog(
    AppSettings settings,
    Directory stagingDir,
    void Function(String message)? onLog,
  ) async {
    final jsonContent = metadataStore.buildExternalCatalogJson();
    final tmpCatalog = File(
      p.join(
        stagingDir.path,
        'calibre_metadata_${DateTime.now().microsecondsSinceEpoch}.tmp',
      ),
    );
    await tmpCatalog.writeAsBytes(utf8.encode(jsonContent), flush: true);
    await storageService.commitVerifiedFile(
      settings: settings,
      verifiedTempFile: tmpCatalog,
      targetFileName: MetadataStore.externalCatalogFileName,
      mimeType: 'application/json',
    );
    onLog?.call(
      'Updated ${MetadataStore.externalCatalogFileName} (${metadataStore.books.length} book(s))',
    );
  }

  Future<void> _safeSendFailedAck(
    AppSettings settings,
    String pin,
    String syncId,
    SyncBookItem item,
    String error,
  ) async {
    try {
      await apiClient.sendAck(
        host: settings.serverHost,
        port: settings.serverPort,
        pin: pin,
        clientId: settings.clientId,
        syncId: syncId,
        bookUid: item.bookUid,
        format: item.format,
        sha256Hex: '',
        ok: false,
        error: error,
      );
    } catch (_) {}
  }

  static String _mimeTypeForFormat(String format) {
    switch (format.toLowerCase()) {
      case 'epub':
        return 'application/epub+zip';
      case 'pdf':
        return 'application/pdf';
      case 'mobi':
        return 'application/x-mobipocket-ebook';
      default:
        return 'application/octet-stream';
    }
  }
}
