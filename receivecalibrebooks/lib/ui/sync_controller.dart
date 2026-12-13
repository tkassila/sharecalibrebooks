import 'package:flutter/foundation.dart';

import '../l10n/app_strings.dart';
import '../models/app_settings.dart';
import '../models/sync_models.dart';
import '../services/book_storage_service.dart';
import '../services/metadata_store.dart';
import '../services/server_api_client.dart';
import '../services/settings_repository.dart';
import '../services/sync_engine.dart';

enum ServerConnectionState {
  unknown,
  checking,
  reachable,
  unreachable,
}

/// Application state controller driving the GUI-triggered book sync workflow.
class SyncController extends ChangeNotifier {
  SyncController({
    required this.settingsRepository,
    required this.metadataStore,
    required this.storageService,
    required this.apiClient,
    required this.syncEngine,
  });

  final SettingsRepository settingsRepository;
  final MetadataStore metadataStore;
  final BookStorageService storageService;
  final ServerApiClient apiClient;
  final SyncEngine syncEngine;

  AppSettings _settings = const AppSettings(
    serverHost: AppSettings.defaultHost,
    serverPort: AppSettings.defaultPort,
    storageMode: StorageMode.directBooks,
    booksDirectory: AppSettings.defaultBooksDirectory,
    deviceName: 'Android',
    clientId: '',
    languageCode: 'fi',
  );

  bool _initialized = false;
  bool _isSyncing = false;
  bool _cancelRequested = false;
  bool _hasStoragePermission = true;
  ServerConnectionState _connectionState = ServerConnectionState.unknown;
  String? _serverName;
  String? _statusMessage;
  String? _lastError;
  SyncProgress? _progress;
  final List<String> _logs = [];

  AppSettings get settings => _settings;
  AppStrings get strings => AppStrings(_settings.languageCode);
  bool get initialized => _initialized;
  bool get isSyncing => _isSyncing;
  bool get cancelRequested => _cancelRequested;
  bool get hasStoragePermission => _hasStoragePermission;
  ServerConnectionState get connectionState => _connectionState;
  String? get serverName => _serverName;
  String? get statusMessage => _statusMessage;
  String? get lastError => _lastError;
  SyncProgress? get progress => _progress;
  List<SyncedBookMetadata> get syncedBooks => metadataStore.books;
  List<String> get logs => List.unmodifiable(_logs);

  /// Called once when the GUI starts: loads preferences & private metadata,
  /// checks storage permission, and probes server reachability.
  Future<void> initialize() async {
    _settings = await settingsRepository.load();
    final nativeInfo = await storageService.getDeviceInfo();
    if (nativeInfo != null) {
      final useDetectedName =
          _settings.deviceName.trim().isEmpty || _settings.deviceName.trim() == 'Android';
      final updatedName = useDetectedName ? nativeInfo.deviceName : _settings.deviceName;
      if (updatedName != _settings.deviceName || _settings.deviceModel != nativeInfo.deviceModel) {
        _settings = _settings.copyWith(
          deviceName: updatedName,
          deviceModel: nativeInfo.deviceModel,
        );
        await settingsRepository.save(_settings);
      }
    }
    await metadataStore.load();
    _hasStoragePermission = await storageService.hasStoragePermission(_settings);
    _initialized = true;
    notifyListeners();
    await checkServerHealth();
  }

  Future<void> checkServerHealth() async {
    _connectionState = ServerConnectionState.checking;
    notifyListeners();
    try {
      final health = await apiClient.checkHealth(
        host: _settings.serverHost,
        port: _settings.serverPort,
      );
      _connectionState = ServerConnectionState.reachable;
      _serverName = health.serverName;
      _appendLog('${strings.serverReachable}: ${health.serverName} (${_settings.displayBaseUrl})');
    } catch (e) {
      _connectionState = ServerConnectionState.unreachable;
      _serverName = null;
      _appendLog('${strings.serverUnreachable} (${_settings.displayBaseUrl}): $e');
    }
    notifyListeners();
  }

  Future<void> updateSettings(AppSettings updated) async {
    _settings = updated;
    await settingsRepository.save(updated);
    _hasStoragePermission = await storageService.hasStoragePermission(_settings);
    notifyListeners();
  }

  Future<void> setLanguage(String languageCode) async {
    await updateSettings(_settings.copyWith(languageCode: languageCode));
  }

  Future<bool> requestDirectPermission() async {
    final granted = await storageService.requestDirectStoragePermission();
    _hasStoragePermission = await storageService.hasStoragePermission(_settings);
    notifyListeners();
    return granted;
  }

  Future<SafSelection?> pickSafFolder() async {
    final selection = await storageService.pickSafDirectory();
    if (selection != null) {
      await updateSettings(
        _settings.copyWith(
          storageMode: StorageMode.safTree,
          safTreeUri: selection.treeUri,
          safDisplayName: selection.displayName,
        ),
      );
      _appendLog('SAF folder selected: ${selection.displayName}');
    }
    return selection;
  }

  void requestCancelSync() {
    if (_isSyncing) {
      _cancelRequested = true;
      _statusMessage = strings.cancellingSync;
      notifyListeners();
    }
  }

  /// Runs a full 2-phase sync using the user-supplied one-time PIN code.
  /// Returns true when the sync completed cleanly (including 0 new books).
  Future<bool> runSync(String oneTimePin) async {
    final cleanPin = oneTimePin.replaceAll(RegExp(r'\s+'), '');
    if (cleanPin.length < 4) {
      _statusMessage = strings.pinRequiredError;
      notifyListeners();
      return false;
    }

    _hasStoragePermission = await storageService.hasStoragePermission(_settings);
    if (!_hasStoragePermission) {
      _statusMessage = _settings.storageMode == StorageMode.safTree
          ? strings.safFolderNotSelected
          : strings.permissionMissing;
      notifyListeners();
      return false;
    }

    _isSyncing = true;
    _cancelRequested = false;
    _progress = null;
    _lastError = null;
    _statusMessage = strings.syncing;
    notifyListeners();

    try {
      final result = await syncEngine.synchronize(
        settings: _settings,
        oneTimePin: cleanPin,
        isCancelled: () => _cancelRequested,
        onProgress: (prog) {
          _progress = prog;
          _lastError = prog.lastError;
          _statusMessage = strings.progressText(
            prog.currentIndex,
            prog.totalCount,
            prog.currentFileName,
            alreadyDelivered: prog.alreadyDeliveredCount,
            totalShared: prog.totalSharedCount,
            downloaded: prog.downloadedCount,
            failed: prog.failedCount,
          );
          notifyListeners();
        },
        onLog: _appendLog,
      );

      _connectionState = ServerConnectionState.reachable;
      _lastError = result.errors.isNotEmpty ? result.errors.last : null;
      if (result.totalOffered == 0) {
        _statusMessage = strings.noNewBooks;
      } else {
        _statusMessage = strings.syncSummary(
          result.downloadedCount,
          result.failedCount,
          metadataOnly: result.metadataOnlyUpdatedCount,
          cancelled: result.cancelled,
        );
      }
      _appendLog(_statusMessage!);
      return result.failedCount == 0 && !result.cancelled;
    } on InvalidPinException {
      _statusMessage = strings.invalidPinError;
      _lastError = strings.invalidPinError;
      _appendLog('ERROR: ${strings.invalidPinError}');
      return false;
    } catch (e) {
      _statusMessage = 'Error: $e';
      _lastError = '$e';
      _appendLog('ERROR: $e');
      return false;
    } finally {
      _isSyncing = false;
      _cancelRequested = false;
      _progress = null;
      notifyListeners();
    }
  }

  void clearLogs() {
    _logs.clear();
    notifyListeners();
  }

  void _appendLog(String line) {
    final now = DateTime.now();
    final hh = now.hour.toString().padLeft(2, '0');
    final mm = now.minute.toString().padLeft(2, '0');
    final ss = now.second.toString().padLeft(2, '0');
    _logs.insert(0, '[$hh:$mm:$ss] $line');
    if (_logs.length > 200) {
      _logs.removeLast();
    }
  }

  @override
  void dispose() {
    apiClient.close();
    super.dispose();
  }
}
