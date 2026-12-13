import 'dart:io';

import 'package:flutter/services.dart';
import 'package:path/path.dart' as p;
import 'package:path_provider/path_provider.dart';

import '../models/app_settings.dart';

/// Result returned when the user selects an Android SAF folder.
class SafSelection {
  const SafSelection({
    required this.treeUri,
    required this.displayName,
  });

  final String treeUri;
  final String displayName;
}

/// Native device identity information reported by Android.
class NativeDeviceInfo {
  const NativeDeviceInfo({
    required this.deviceName,
    required this.deviceModel,
  });

  final String deviceName;
  final String deviceModel;
}

/// Abstract storage service for committing verified temporary book files to the target folder.
abstract class BookStorageService {
  /// Returns native device model & friendly name (e.g. "Samsung SM-S918B (Android 14)").
  Future<NativeDeviceInfo?> getDeviceInfo();
  /// Returns a writable staging directory for temporary .tmp downloads before verification.
  Future<Directory> getStagingDirectory();

  /// Checks whether the currently configured storage mode is permitted and ready.
  Future<bool> hasStoragePermission(AppSettings settings);

  /// Requests Android storage permission for direct /Books access.
  Future<bool> requestDirectStoragePermission();

  /// Opens Android's Storage Access Framework (SAF) folder picker.
  Future<SafSelection?> pickSafDirectory();

  /// Lists actual book filenames currently present in the destination folder (/Books or SAF).
  /// Excludes temporary .tmp files and calibre_metadata.json.
  Future<Set<String>> listExistingFileNames(AppSettings settings);

  /// Commits a SHA-256-verified temporary file into the destination folder under [targetFileName].
  /// Removes [verifiedTempFile] after committing.
  Future<void> commitVerifiedFile({
    required AppSettings settings,
    required File verifiedTempFile,
    required String targetFileName,
    required String mimeType,
  });
}

/// Direct filesystem implementation used on desktop/tests and for direct /Books paths.
class DirectDirectoryBookStorage implements BookStorageService {
  DirectDirectoryBookStorage({
    Future<Directory> Function()? stagingDirectoryProvider,
  }) : _stagingDirectoryProvider =
            stagingDirectoryProvider ?? getTemporaryDirectory;

  final Future<Directory> Function() _stagingDirectoryProvider;

  @override
  Future<NativeDeviceInfo?> getDeviceInfo() async => null;

  @override
  Future<Directory> getStagingDirectory() async {
    final base = await _stagingDirectoryProvider();
    final staging = Directory(p.join(base.path, 'calibre_sync_tmp'));
    if (!await staging.exists()) {
      await staging.create(recursive: true);
    }
    return staging;
  }

  @override
  Future<bool> hasStoragePermission(AppSettings settings) async => true;

  @override
  Future<bool> requestDirectStoragePermission() async => true;

  @override
  Future<SafSelection?> pickSafDirectory() async => null;

  @override
  Future<Set<String>> listExistingFileNames(AppSettings settings) async {
    final targetDir = Directory(settings.booksDirectory);
    if (!await targetDir.exists()) {
      return <String>{};
    }
    final names = <String>{};
    await for (final entity in targetDir.list(followLinks: false)) {
      if (entity is File) {
        final name = p.basename(entity.path);
        if (_isTrackableBookFileName(name)) {
          names.add(name);
        }
      }
    }
    return names;
  }

  @override
  Future<void> commitVerifiedFile({
    required AppSettings settings,
    required File verifiedTempFile,
    required String targetFileName,
    required String mimeType,
  }) async {
    final targetDir = Directory(settings.booksDirectory);
    if (!await targetDir.exists()) {
      await targetDir.create(recursive: true);
    }
    final safeName = p.basename(targetFileName);
    final finalPath = p.join(targetDir.path, safeName);
    final destination = File(finalPath);
    if (await destination.exists()) {
      await destination.delete();
    }
    try {
      await verifiedTempFile.rename(finalPath);
    } on FileSystemException {
      // Cross-device rename fallback: copy into sibling .tmp in targetDir, then atomic rename
      final siblingTmp = File('$finalPath.tmp');
      await verifiedTempFile.copy(siblingTmp.path);
      await siblingTmp.rename(finalPath);
      if (await verifiedTempFile.exists()) {
        await verifiedTempFile.delete();
      }
    }
  }
}

/// Android implementation bridging to MainActivity Kotlin MethodChannel for BOTH:
/// 1) Direct /Books folder (MANAGE_EXTERNAL_STORAGE on Android 11+, WRITE_EXTERNAL_STORAGE on <=10)
/// 2) Android Storage Access Framework (SAF) DocumentTree URI.
class AndroidPlatformBookStorage implements BookStorageService {
  AndroidPlatformBookStorage({
    BookStorageService? fallbackDirectStorage,
  }) : _directFallback = fallbackDirectStorage ?? DirectDirectoryBookStorage();

  static const MethodChannel _channel =
      MethodChannel('com.metait.receivecalibrebooks/storage');

  final BookStorageService _directFallback;

  @override
  Future<NativeDeviceInfo?> getDeviceInfo() async {
    if (!Platform.isAndroid) {
      return null;
    }
    try {
      final result =
          await _channel.invokeMapMethod<String, dynamic>('getDeviceInfo');
      if (result == null) {
        return null;
      }
      final name = (result['deviceName'] as String?)?.trim() ?? '';
      final model = (result['deviceModel'] as String?)?.trim() ?? '';
      if (name.isEmpty && model.isEmpty) {
        return null;
      }
      return NativeDeviceInfo(
        deviceName: name.isNotEmpty ? name : model,
        deviceModel: model.isNotEmpty ? model : name,
      );
    } catch (_) {
      return null;
    }
  }

  @override
  Future<Directory> getStagingDirectory() =>
      _directFallback.getStagingDirectory();

  @override
  Future<bool> hasStoragePermission(AppSettings settings) async {
    if (!Platform.isAndroid) {
      return true;
    }
    if (settings.storageMode == StorageMode.safTree) {
      if (settings.safTreeUri == null || settings.safTreeUri!.isEmpty) {
        return false;
      }
      final result = await _channel.invokeMethod<bool>(
        'hasSafPermission',
        {'treeUri': settings.safTreeUri},
      );
      return result ?? false;
    }
    final result = await _channel.invokeMethod<bool>('hasDirectStoragePermission');
    return result ?? false;
  }

  @override
  Future<bool> requestDirectStoragePermission() async {
    if (!Platform.isAndroid) {
      return true;
    }
    final result =
        await _channel.invokeMethod<bool>('requestDirectStoragePermission');
    return result ?? false;
  }

  @override
  Future<SafSelection?> pickSafDirectory() async {
    if (!Platform.isAndroid) {
      return null;
    }
    final result =
        await _channel.invokeMapMethod<String, dynamic>('pickSafDirectory');
    if (result == null) {
      return null;
    }
    final uri = result['treeUri'] as String?;
    if (uri == null || uri.isEmpty) {
      return null;
    }
    final name = (result['displayName'] as String?) ?? uri;
    return SafSelection(treeUri: uri, displayName: name);
  }

  @override
  Future<Set<String>> listExistingFileNames(AppSettings settings) async {
    if (!Platform.isAndroid || settings.storageMode == StorageMode.directBooks) {
      return _directFallback.listExistingFileNames(settings);
    }
    final treeUri = settings.safTreeUri;
    if (treeUri == null || treeUri.isEmpty) {
      return <String>{};
    }
    final rawList = await _channel.invokeListMethod<String>(
      'listSafFileNames',
      {'treeUri': treeUri},
    );
    if (rawList == null) {
      return <String>{};
    }
    return rawList.where(_isTrackableBookFileName).toSet();
  }

  @override
  Future<void> commitVerifiedFile({
    required AppSettings settings,
    required File verifiedTempFile,
    required String targetFileName,
    required String mimeType,
  }) async {
    if (!Platform.isAndroid || settings.storageMode == StorageMode.directBooks) {
      await _directFallback.commitVerifiedFile(
        settings: settings,
        verifiedTempFile: verifiedTempFile,
        targetFileName: targetFileName,
        mimeType: mimeType,
      );
      return;
    }

    final treeUri = settings.safTreeUri;
    if (treeUri == null || treeUri.isEmpty) {
      throw StateError('SAF tree URI is not configured.');
    }

    await _channel.invokeMethod<void>('writeFileToSaf', {
      'treeUri': treeUri,
      'sourcePath': verifiedTempFile.path,
      'fileName': p.basename(targetFileName),
      'mimeType': mimeType,
    });
    if (await verifiedTempFile.exists()) {
      await verifiedTempFile.delete();
    }
  }
}

bool _isTrackableBookFileName(String name) {
  final lower = name.trim().toLowerCase();
  if (lower.isEmpty) return false;
  if (lower == 'calibre_metadata.json') return false;
  if (lower.endsWith('.tmp')) return false;
  return true;
}
