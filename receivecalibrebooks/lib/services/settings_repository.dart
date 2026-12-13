import 'package:shared_preferences/shared_preferences.dart';
import 'package:uuid/uuid.dart';

import '../models/app_settings.dart';

/// Persists user preferences and a stable device UUID clientId using SharedPreferences.
class SettingsRepository {
  static const _keyHost = 'server_host';
  static const _keyPort = 'server_port';
  static const _keyStorageMode = 'storage_mode';
  static const _keyBooksDir = 'books_directory';
  static const _keySafUri = 'saf_tree_uri';
  static const _keySafName = 'saf_display_name';
  static const _keyDeviceName = 'device_name';
  static const _keyDeviceModel = 'device_model';
  static const _keyClientId = 'client_id';
  static const _keyLanguage = 'language_code';

  Future<AppSettings> load() async {
    final prefs = await SharedPreferences.getInstance();
    var clientId = prefs.getString(_keyClientId);
    if (clientId == null || clientId.isEmpty) {
      clientId = const Uuid().v4();
      await prefs.setString(_keyClientId, clientId);
    }

    return AppSettings(
      serverHost: prefs.getString(_keyHost) ?? AppSettings.defaultHost,
      serverPort: prefs.getInt(_keyPort) ?? AppSettings.defaultPort,
      storageMode: StorageMode.fromWire(prefs.getString(_keyStorageMode)),
      booksDirectory:
          prefs.getString(_keyBooksDir) ?? AppSettings.defaultBooksDirectory,
      safTreeUri: prefs.getString(_keySafUri),
      safDisplayName: prefs.getString(_keySafName),
      deviceName: prefs.getString(_keyDeviceName) ?? 'Android',
      deviceModel: prefs.getString(_keyDeviceModel),
      clientId: clientId,
      languageCode: prefs.getString(_keyLanguage) ?? 'fi',
    );
  }

  Future<void> save(AppSettings settings) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_keyHost, settings.serverHost.trim());
    await prefs.setInt(_keyPort, settings.serverPort);
    await prefs.setString(_keyStorageMode, settings.storageMode.name);
    await prefs.setString(_keyBooksDir, settings.booksDirectory.trim());
    if (settings.safTreeUri != null && settings.safTreeUri!.isNotEmpty) {
      await prefs.setString(_keySafUri, settings.safTreeUri!);
    } else {
      await prefs.remove(_keySafUri);
    }
    if (settings.safDisplayName != null &&
        settings.safDisplayName!.isNotEmpty) {
      await prefs.setString(_keySafName, settings.safDisplayName!);
    } else {
      await prefs.remove(_keySafName);
    }
    await prefs.setString(_keyDeviceName, settings.deviceName.trim());
    if (settings.deviceModel != null && settings.deviceModel!.isNotEmpty) {
      await prefs.setString(_keyDeviceModel, settings.deviceModel!.trim());
    }
    await prefs.setString(_keyClientId, settings.clientId);
    await prefs.setString(_keyLanguage, settings.languageCode);
  }
}
