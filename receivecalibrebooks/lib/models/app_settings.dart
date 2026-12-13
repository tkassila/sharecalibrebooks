/// Supported Android storage strategies for writing downloaded books.
enum StorageMode {
  directBooks,
  safTree;

  static StorageMode fromWire(String? raw) {
    return raw == 'safTree' ? StorageMode.safTree : StorageMode.directBooks;
  }
}

/// Persistent client preferences.
/// One-time PINs are intentionally excluded and never stored here.
class AppSettings {
  const AppSettings({
    required this.serverHost,
    required this.serverPort,
    required this.storageMode,
    required this.booksDirectory,
    required this.deviceName,
    required this.clientId,
    required this.languageCode,
    this.deviceModel,
    this.safTreeUri,
    this.safDisplayName,
  });

  static const String defaultBooksDirectory = '/storage/emulated/0/Books';
  static const String defaultHost = '192.168.1.100';
  static const int defaultPort = 8080;

  final String serverHost;
  final int serverPort;
  final StorageMode storageMode;
  final String booksDirectory;
  final String? safTreeUri;
  final String? safDisplayName;
  final String deviceName;
  final String? deviceModel;
  final String clientId;
  final String languageCode;

  String get displayBaseUrl => 'http://$serverHost:$serverPort';

  String get activeDestinationSummary {
    if (storageMode == StorageMode.safTree) {
      if (safDisplayName != null && safDisplayName!.isNotEmpty) {
        return 'SAF: $safDisplayName';
      }
      if (safTreeUri != null && safTreeUri!.isNotEmpty) {
        return 'SAF: $safTreeUri';
      }
      return 'SAF';
    }
    return booksDirectory;
  }

  AppSettings copyWith({
    String? serverHost,
    int? serverPort,
    StorageMode? storageMode,
    String? booksDirectory,
    String? safTreeUri,
    bool clearSafTreeUri = false,
    String? safDisplayName,
    bool clearSafDisplayName = false,
    String? deviceName,
    String? deviceModel,
    String? clientId,
    String? languageCode,
  }) {
    return AppSettings(
      serverHost: serverHost ?? this.serverHost,
      serverPort: serverPort ?? this.serverPort,
      storageMode: storageMode ?? this.storageMode,
      booksDirectory: booksDirectory ?? this.booksDirectory,
      safTreeUri: clearSafTreeUri ? null : (safTreeUri ?? this.safTreeUri),
      safDisplayName: clearSafDisplayName
          ? null
          : (safDisplayName ?? this.safDisplayName),
      deviceName: deviceName ?? this.deviceName,
      deviceModel: deviceModel ?? this.deviceModel,
      clientId: clientId ?? this.clientId,
      languageCode: languageCode ?? this.languageCode,
    );
  }
}
