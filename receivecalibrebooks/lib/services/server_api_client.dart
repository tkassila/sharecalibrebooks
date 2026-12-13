import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:crypto/crypto.dart';
import 'package:http/http.dart' as http;

import '../models/sync_models.dart';

/// Exception thrown when the server rejects the one-time PIN (HTTP 401).
class InvalidPinException implements Exception {
  const InvalidPinException([this.message = 'Invalid or expired one-time PIN']);
  final String message;

  @override
  String toString() => message;
}

/// Exception thrown on non-2xx server responses or network failures.
class ApiException implements Exception {
  const ApiException(this.statusCode, this.message);
  final int statusCode;
  final String message;

  @override
  String toString() => 'HTTP $statusCode: $message';
}

/// Result of streaming a book binary to a temporary file while hashing SHA-256.
class DownloadedTempFile {
  const DownloadedTempFile({
    required this.file,
    required this.bytesWritten,
    required this.actualSha256,
    this.serverSha256Header,
  });

  final File file;
  final int bytesWritten;
  final String actualSha256;
  final String? serverSha256Header;
}

/// HTTP client for communicating with the ShareCalibreBooks Javalin server.
/// One-time PIN values are always sent strictly as HTTP path segments (/api/v1/pin/{pin}/...)
/// and never as query parameters or persisted in the base URL.
class ServerApiClient {
  ServerApiClient({
    http.Client? httpClient,
    this.timeout = const Duration(seconds: 15),
  }) : _httpClient = httpClient ?? http.Client();

  final http.Client _httpClient;
  final Duration timeout;

  Uri _buildUri(String host, int port, String path) {
    final normalizedPath = path.startsWith('/') ? path : '/$path';
    return Uri(scheme: 'http', host: host.trim(), port: port, path: normalizedPath);
  }

  /// Checks whether the JavaFX HTTP server is reachable without consuming a PIN.
  Future<HealthInfo> checkHealth({
    required String host,
    required int port,
  }) async {
    final uri = _buildUri(host, port, '/api/v1/health');
    final response = await _httpClient.get(uri).timeout(timeout);
    if (response.statusCode != 200) {
      throw ApiException(response.statusCode, response.body);
    }
    return HealthInfo.fromJson(
      jsonDecode(utf8.decode(response.bodyBytes)) as Map<String, dynamic>,
    );
  }

  /// Phase 1: Requests the JSON sync manifest using the one-time PIN in the HTTP path.
  Future<SyncResponse> requestSync({
    required String host,
    required int port,
    required String pin,
    required String clientId,
    required String deviceName,
    required String appVersion,
    String? deviceModel,
    DateTime? lastSyncAt,
    List<ClientLocalFile> localFiles = const [],
    bool inventoryVerified = false,
    List<String> existingFileNames = const [],
  }) async {
    final cleanPin = Uri.encodeComponent(pin.trim());
    final cleanClientId = Uri.encodeComponent(clientId.trim());
    final uri = _buildUri(
      host,
      port,
      '/api/v1/pin/$cleanPin/clients/$cleanClientId/sync',
    );

    final payload = {
      'deviceName': deviceName,
      'deviceModel': deviceModel,
      'appVersion': appVersion,
      'lastSyncAt': lastSyncAt?.toUtc().toIso8601String(),
      'localFiles': localFiles.map((f) => f.toJson()).toList(),
      'inventoryVerified': inventoryVerified,
      'existingFileNames': existingFileNames,
    };

    final response = await _httpClient
        .post(
          uri,
          headers: const {'Content-Type': 'application/json; charset=utf-8'},
          body: jsonEncode(payload),
        )
        .timeout(timeout);

    if (response.statusCode == 401) {
      throw const InvalidPinException();
    }
    if (response.statusCode != 200) {
      throw ApiException(response.statusCode, response.body);
    }

    return SyncResponse.fromJson(
      jsonDecode(utf8.decode(response.bodyBytes)) as Map<String, dynamic>,
    );
  }

  /// Phase 2: Streams a single book binary directly into [tempFile] while computing SHA-256.
  Future<DownloadedTempFile> downloadBookToTempFile({
    required String host,
    required int port,
    required String downloadPath,
    required File tempFile,
  }) async {
    final uri = _buildUri(host, port, downloadPath);
    final request = http.Request('GET', uri);
    // Request raw uncompressed bytes so Content-Length and SHA-256 always match exact file bytes
    request.headers['Accept-Encoding'] = 'identity';
    final streamed = await _httpClient.send(request).timeout(timeout);

    if (streamed.statusCode == 401) {
      await streamed.stream.drain<void>();
      throw const InvalidPinException();
    }
    if (streamed.statusCode != 200) {
      final errBody = await streamed.stream.bytesToString();
      throw ApiException(streamed.statusCode, errBody);
    }

    final serverShaHeader = streamed.headers['x-file-sha256'];
    final digestSink = _DigestAccumulator();
    final hashInput = sha256.startChunkedConversion(digestSink);
    final fileSink = tempFile.openWrite();
    var bytesWritten = 0;

    try {
      await for (final chunk in streamed.stream.timeout(const Duration(seconds: 60))) {
        fileSink.add(chunk);
        hashInput.add(chunk);
        bytesWritten += chunk.length;
      }
      await fileSink.flush();
      await fileSink.close();
      hashInput.close();
    } catch (e) {
      await fileSink.close();
      if (await tempFile.exists()) {
        await tempFile.delete();
      }
      rethrow;
    }

    return DownloadedTempFile(
      file: tempFile,
      bytesWritten: bytesWritten,
      actualSha256: digestSink.digest.toString(),
      serverSha256Header: serverShaHeader,
    );
  }

  /// Sends per-book acknowledgement after verified storage commit (or metadata-only update).
  Future<void> sendAck({
    required String host,
    required int port,
    required String pin,
    required String clientId,
    required String syncId,
    required String bookUid,
    required String format,
    required String sha256Hex,
    required bool ok,
    String? metadataSha256,
    String? error,
  }) async {
    final cleanPin = Uri.encodeComponent(pin.trim());
    final cleanClientId = Uri.encodeComponent(clientId.trim());
    final uri = _buildUri(
      host,
      port,
      '/api/v1/pin/$cleanPin/clients/$cleanClientId/ack',
    );

    final payload = {
      'syncId': syncId,
      'bookUid': bookUid,
      'format': format,
      'sha256': sha256Hex,
      'metadataSha256': metadataSha256,
      'status': ok ? 'OK' : 'FAILED',
      'error': error,
    };

    final response = await _httpClient
        .post(
          uri,
          headers: const {'Content-Type': 'application/json; charset=utf-8'},
          body: jsonEncode(payload),
        )
        .timeout(timeout);

    if (response.statusCode == 401) {
      throw const InvalidPinException();
    }
    if (response.statusCode != 200) {
      throw ApiException(response.statusCode, response.body);
    }
  }

  /// Marks the sync session complete so the server rotates the one-time PIN immediately.
  Future<void> completeSync({
    required String host,
    required int port,
    required String pin,
    required String clientId,
    required String syncId,
  }) async {
    final cleanPin = Uri.encodeComponent(pin.trim());
    final cleanClientId = Uri.encodeComponent(clientId.trim());
    final uri = _buildUri(
      host,
      port,
      '/api/v1/pin/$cleanPin/clients/$cleanClientId/sync/complete',
    );

    final response = await _httpClient
        .post(
          uri,
          headers: const {'Content-Type': 'application/json; charset=utf-8'},
          body: jsonEncode({'syncId': syncId}),
        )
        .timeout(timeout);

    if (response.statusCode != 200 && response.statusCode != 401) {
      throw ApiException(response.statusCode, response.body);
    }
  }

  void close() {
    _httpClient.close();
  }
}

class _DigestAccumulator implements Sink<Digest> {
  late Digest digest;

  @override
  void add(Digest data) {
    digest = data;
  }

  @override
  void close() {}
}
