/// Health response from GET /api/v1/health.
class HealthInfo {
  const HealthInfo({
    required this.status,
    required this.apiVersion,
    required this.serverName,
  });

  final String status;
  final int apiVersion;
  final String serverName;

  factory HealthInfo.fromJson(Map<String, dynamic> json) {
    return HealthInfo(
      status: (json['status'] as String?) ?? 'unknown',
      apiVersion: (json['apiVersion'] as num?)?.toInt() ?? 1,
      serverName: (json['serverName'] as String?) ?? 'ShareCalibreBooks',
    );
  }
}

/// Optional local file summary sent in POST /sync so the server avoids redundant downloads.
class ClientLocalFile {
  const ClientLocalFile({
    required this.fileName,
    required this.fileSize,
    required this.sha256,
  });

  final String fileName;
  final int fileSize;
  final String sha256;

  Map<String, dynamic> toJson() => {
        'fileName': fileName,
        'fileSize': fileSize,
        'sha256': sha256,
      };
}

/// Book item returned in the Phase 1 sync JSON manifest, including full Calibre SQL metadata.
class SyncBookItem {
  const SyncBookItem({
    required this.bookUid,
    required this.libraryName,
    required this.calibreId,
    required this.title,
    required this.authors,
    required this.tags,
    required this.format,
    required this.targetFileName,
    required this.fileSize,
    required this.sha256,
    required this.reason,
    required this.downloadPath,
    this.calibreUuid,
    this.series,
    this.seriesIndex,
    this.description,
    this.publisher,
    this.languages = const [],
    this.pubDate,
    this.identifiers = const {},
    this.rating,
    this.hasCover = false,
    this.metadataSha256,
    this.modifiedAt,
  });

  final String bookUid;
  final String libraryName;
  final int calibreId;
  final String? calibreUuid;
  final String title;
  final List<String> authors;
  final String? series;
  final double? seriesIndex;
  final List<String> tags;
  final String? description;
  final String? publisher;
  final List<String> languages;
  final DateTime? pubDate;
  final Map<String, String> identifiers;
  final double? rating;
  final bool hasCover;
  final String format;
  final String targetFileName;
  final int fileSize;
  final String sha256;
  final String? metadataSha256;
  final DateTime? modifiedAt;
  final String reason;
  final String downloadPath;

  bool get isMetadataOnlyUpdate => reason.toUpperCase() == 'METADATA_UPDATED';

  factory SyncBookItem.fromJson(Map<String, dynamic> json) {
    final rawIdentifiers = json['identifiers'] as Map<String, dynamic>?;
    final identifiers = <String, String>{};
    if (rawIdentifiers != null) {
      rawIdentifiers.forEach((k, v) {
        if (v != null) {
          identifiers[k] = v.toString();
        }
      });
    }

    return SyncBookItem(
      bookUid: json['bookUid'] as String,
      libraryName: (json['libraryName'] as String?) ?? '',
      calibreId: (json['calibreId'] as num?)?.toInt() ?? 0,
      calibreUuid: json['calibreUuid'] as String?,
      title: (json['title'] as String?) ?? '',
      authors: ((json['authors'] as List<dynamic>?) ?? const [])
          .map((e) => e.toString())
          .toList(),
      series: json['series'] as String?,
      seriesIndex: (json['seriesIndex'] as num?)?.toDouble(),
      tags: ((json['tags'] as List<dynamic>?) ?? const [])
          .map((e) => e.toString())
          .toList(),
      description: json['description'] as String?,
      publisher: json['publisher'] as String?,
      languages: ((json['languages'] as List<dynamic>?) ?? const [])
          .map((e) => e.toString())
          .toList(),
      pubDate: json['pubDate'] != null
          ? DateTime.tryParse(json['pubDate'] as String)
          : null,
      identifiers: identifiers,
      rating: (json['rating'] as num?)?.toDouble(),
      hasCover: (json['hasCover'] as bool?) ?? false,
      format: (json['format'] as String?) ?? '',
      targetFileName: json['targetFileName'] as String,
      fileSize: (json['fileSize'] as num?)?.toInt() ?? 0,
      sha256: json['sha256'] as String,
      metadataSha256: json['metadataSha256'] as String?,
      modifiedAt: json['modifiedAt'] != null
          ? DateTime.tryParse(json['modifiedAt'] as String)
          : null,
      reason: (json['reason'] as String?) ?? 'NEW',
      downloadPath: json['downloadPath'] as String,
    );
  }
}

/// Phase 1 response from POST /api/v1/pin/{pin}/clients/{clientId}/sync.
class SyncResponse {
  const SyncResponse({
    required this.syncId,
    required this.pinRotated,
    required this.items,
    this.serverTime,
    this.totalSharedCount = 0,
    this.alreadyDeliveredCount = 0,
  });

  final String syncId;
  final DateTime? serverTime;
  final bool pinRotated;
  final int totalSharedCount;
  final int alreadyDeliveredCount;
  final List<SyncBookItem> items;

  factory SyncResponse.fromJson(Map<String, dynamic> json) {
    final rawItems = (json['items'] as List<dynamic>?) ?? const [];
    final items = rawItems
        .map((e) => SyncBookItem.fromJson(e as Map<String, dynamic>))
        .toList();
    return SyncResponse(
      syncId: json['syncId'] as String,
      serverTime: json['serverTime'] != null
          ? DateTime.tryParse(json['serverTime'] as String)
          : null,
      pinRotated: (json['pinRotated'] as bool?) ?? false,
      totalSharedCount:
          (json['totalSharedCount'] as num?)?.toInt() ?? items.length,
      alreadyDeliveredCount:
          (json['alreadyDeliveredCount'] as num?)?.toInt() ?? 0,
      items: items,
    );
  }
}

/// Book metadata persisted both in the app's private directory and exported into
/// /Books/calibre_metadata.json for external e-book reader apps.
class SyncedBookMetadata {
  const SyncedBookMetadata({
    required this.bookUid,
    required this.libraryName,
    required this.calibreId,
    required this.title,
    required this.authors,
    required this.tags,
    required this.format,
    required this.targetFileName,
    required this.fileSize,
    required this.sha256,
    required this.syncedAt,
    this.calibreUuid,
    this.series,
    this.seriesIndex,
    this.description,
    this.publisher,
    this.languages = const [],
    this.pubDate,
    this.identifiers = const {},
    this.rating,
    this.hasCover = false,
    this.metadataSha256,
    this.modifiedAt,
  });

  final String bookUid;
  final String libraryName;
  final int calibreId;
  final String? calibreUuid;
  final String title;
  final List<String> authors;
  final String? series;
  final double? seriesIndex;
  final List<String> tags;
  final String? description;
  final String? publisher;
  final List<String> languages;
  final DateTime? pubDate;
  final Map<String, String> identifiers;
  final double? rating;
  final bool hasCover;
  final String format;
  final String targetFileName;
  final int fileSize;
  final String sha256;
  final String? metadataSha256;
  final DateTime? modifiedAt;
  final DateTime syncedAt;

  factory SyncedBookMetadata.fromSyncItem(SyncBookItem item, DateTime syncedAt) {
    return SyncedBookMetadata(
      bookUid: item.bookUid,
      libraryName: item.libraryName,
      calibreId: item.calibreId,
      calibreUuid: item.calibreUuid,
      title: item.title,
      authors: item.authors,
      series: item.series,
      seriesIndex: item.seriesIndex,
      tags: item.tags,
      description: item.description,
      publisher: item.publisher,
      languages: item.languages,
      pubDate: item.pubDate,
      identifiers: item.identifiers,
      rating: item.rating,
      hasCover: item.hasCover,
      format: item.format,
      targetFileName: item.targetFileName,
      fileSize: item.fileSize,
      sha256: item.sha256,
      metadataSha256: item.metadataSha256,
      modifiedAt: item.modifiedAt,
      syncedAt: syncedAt,
    );
  }

  /// Internal app storage JSON format.
  Map<String, dynamic> toJson() => {
        'bookUid': bookUid,
        'libraryName': libraryName,
        'calibreId': calibreId,
        'calibreUuid': calibreUuid,
        'title': title,
        'authors': authors,
        'series': series,
        'seriesIndex': seriesIndex,
        'tags': tags,
        'description': description,
        'publisher': publisher,
        'languages': languages,
        'pubDate': pubDate?.toUtc().toIso8601String(),
        'identifiers': identifiers,
        'rating': rating,
        'hasCover': hasCover,
        'format': format,
        'targetFileName': targetFileName,
        'fileSize': fileSize,
        'sha256': sha256,
        'metadataSha256': metadataSha256,
        'modifiedAt': modifiedAt?.toUtc().toIso8601String(),
        'syncedAt': syncedAt.toUtc().toIso8601String(),
      };

  /// Clean external /Books/calibre_metadata.json entry format for reader apps.
  Map<String, dynamic> toExternalCatalogEntry() => {
        'fileName': targetFileName,
        'format': format,
        'fileSize': fileSize,
        'fileSha256': sha256,
        'metadataSha256': metadataSha256,
        'bookUid': bookUid,
        'calibreId': calibreId,
        'calibreUuid': calibreUuid,
        'libraryName': libraryName,
        'title': title,
        'authors': authors,
        'series': series,
        'seriesIndex': seriesIndex,
        'tags': tags,
        'description': description,
        'publisher': publisher,
        'languages': languages,
        'pubDate': pubDate?.toUtc().toIso8601String(),
        'identifiers': identifiers,
        'rating': rating,
        'hasCover': hasCover,
        'modifiedAt': modifiedAt?.toUtc().toIso8601String(),
        'syncedAt': syncedAt.toUtc().toIso8601String(),
      };

  factory SyncedBookMetadata.fromJson(Map<String, dynamic> json) {
    final rawIdentifiers = json['identifiers'] as Map<String, dynamic>?;
    final identifiers = <String, String>{};
    if (rawIdentifiers != null) {
      rawIdentifiers.forEach((k, v) {
        if (v != null) {
          identifiers[k] = v.toString();
        }
      });
    }

    return SyncedBookMetadata(
      bookUid: json['bookUid'] as String,
      libraryName: (json['libraryName'] as String?) ?? '',
      calibreId: (json['calibreId'] as num?)?.toInt() ?? 0,
      calibreUuid: json['calibreUuid'] as String?,
      title: (json['title'] as String?) ?? '',
      authors: ((json['authors'] as List<dynamic>?) ?? const [])
          .map((e) => e.toString())
          .toList(),
      series: json['series'] as String?,
      seriesIndex: (json['seriesIndex'] as num?)?.toDouble(),
      tags: ((json['tags'] as List<dynamic>?) ?? const [])
          .map((e) => e.toString())
          .toList(),
      description: json['description'] as String?,
      publisher: json['publisher'] as String?,
      languages: ((json['languages'] as List<dynamic>?) ?? const [])
          .map((e) => e.toString())
          .toList(),
      pubDate: json['pubDate'] != null
          ? DateTime.tryParse(json['pubDate'] as String)
          : null,
      identifiers: identifiers,
      rating: (json['rating'] as num?)?.toDouble(),
      hasCover: (json['hasCover'] as bool?) ?? false,
      format: (json['format'] as String?) ?? '',
      targetFileName: (json['targetFileName'] as String?) ?? '',
      fileSize: (json['fileSize'] as num?)?.toInt() ?? 0,
      sha256: (json['sha256'] as String?) ?? '',
      metadataSha256: json['metadataSha256'] as String?,
      modifiedAt: json['modifiedAt'] != null
          ? DateTime.tryParse(json['modifiedAt'] as String)
          : null,
      syncedAt: DateTime.tryParse((json['syncedAt'] as String?) ?? '') ??
          DateTime.now().toUtc(),
    );
  }
}

/// Progress snapshot emitted while downloading books.
class SyncProgress {
  const SyncProgress({
    required this.currentIndex,
    required this.totalCount,
    required this.currentFileName,
    this.alreadyDeliveredCount = 0,
    this.totalSharedCount = 0,
    this.downloadedCount = 0,
    this.failedCount = 0,
    this.lastError,
  });

  final int currentIndex;
  final int totalCount;
  final String currentFileName;
  final int alreadyDeliveredCount;
  final int totalSharedCount;
  final int downloadedCount;
  final int failedCount;
  final String? lastError;

  double get fraction => totalCount == 0 ? 0.0 : currentIndex / totalCount;
}

/// Final summary of a single sync run.
class SyncResult {
  const SyncResult({
    required this.totalOffered,
    required this.downloadedCount,
    required this.failedCount,
    required this.errors,
    this.metadataOnlyUpdatedCount = 0,
    this.alreadyDeliveredCount = 0,
    this.totalSharedCount = 0,
    this.cancelled = false,
  });

  final int totalOffered;
  final int downloadedCount;
  final int failedCount;
  final List<String> errors;
  final int metadataOnlyUpdatedCount;
  final int alreadyDeliveredCount;
  final int totalSharedCount;
  final bool cancelled;
}
