import 'dart:convert';
import 'dart:io';

import 'package:crypto/crypto.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:path/path.dart' as p;
import 'package:receivecalibrebooks/models/app_settings.dart';
import 'package:receivecalibrebooks/services/book_storage_service.dart';
import 'package:receivecalibrebooks/services/metadata_store.dart';
import 'package:receivecalibrebooks/services/server_api_client.dart';
import 'package:receivecalibrebooks/services/sync_engine.dart';

void main() {
  late Directory tempRoot;
  late Directory booksDir;
  late Directory appMetaDir;
  late Directory stagingRoot;

  setUp(() async {
    tempRoot = await Directory.systemTemp.createTemp('receive_calibre_test_');
    booksDir = Directory(p.join(tempRoot.path, 'Books'));
    appMetaDir = Directory(p.join(tempRoot.path, 'app_private'));
    stagingRoot = Directory(p.join(tempRoot.path, 'staging'));
    await booksDir.create(recursive: true);
    await appMetaDir.create(recursive: true);
    await stagingRoot.create(recursive: true);
  });

  tearDown(() async {
    if (await tempRoot.exists()) {
      await tempRoot.delete(recursive: true);
    }
  });

  AppSettings buildSettings(int port) {
    return AppSettings(
      serverHost: '127.0.0.1',
      serverPort: port,
      storageMode: StorageMode.directBooks,
      booksDirectory: booksDir.path,
      deviceName: 'TestPhone',
      deviceModel: 'Google Pixel 8 (Android 14)',
      clientId: 'device-uuid-test-1',
      languageCode: 'fi',
    );
  }

  test('downloads verified books to /Books, stores metadata privately, and sends per-book ACK', () async {
    const activePin = '654321';
    final epubBytes = utf8.encode('EPUB-TEST-BYTES-ÄÖÅ');
    final pdfBytes = utf8.encode('%PDF-1.4-TEST-BYTES');
    final epubSha = sha256.convert(epubBytes).toString();
    final pdfSha = sha256.convert(pdfBytes).toString();

    final ackedUids = <String>[];
    var completed = false;
    final observedPaths = <String>[];

    final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    addTearDown(() => server.close(force: true));

    server.listen((request) async {
      observedPaths.add(request.uri.toString());
      // Ensure PIN is strictly in path, never in query parameters
      expect(request.uri.queryParameters.containsKey('pin'), isFalse);

      final path = request.uri.path;
      if (path == '/api/v1/pin/$activePin/clients/device-uuid-test-1/sync' &&
          request.method == 'POST') {
        final syncReqBody =
            jsonDecode(await utf8.decoder.bind(request).join()) as Map<String, dynamic>;
        expect(syncReqBody['deviceName'], 'TestPhone');
        expect(syncReqBody['deviceModel'], 'Google Pixel 8 (Android 14)');
        request.response
          ..statusCode = 200
          ..headers.contentType = ContentType.json
          ..write(
            jsonEncode({
              'syncId': 'sync-001',
              'serverTime': '2026-12-09T16:00:00Z',
              'pinRotated': false,
              'items': [
                {
                  'bookUid': 'uid-1',
                  'libraryName': 'Calibre',
                  'calibreId': 1,
                  'calibreUuid': 'uuid-001',
                  'title': 'Sinuhe egyptiläinen',
                  'authors': ['Mika Waltari'],
                  'tags': ['Klassikko'],
                  'description': 'Historiallinen romaani',
                  'publisher': 'WSOY',
                  'languages': ['fin'],
                  'identifiers': {'isbn': '9789510345678'},
                  'rating': 5.0,
                  'hasCover': true,
                  'format': 'epub',
                  'targetFileName': 'Mika Waltari - Sinuhe egyptiläinen.epub',
                  'fileSize': epubBytes.length,
                  'sha256': epubSha,
                  'metadataSha256': 'meta-sha-1',
                  'reason': 'NEW',
                  'downloadPath': '/api/v1/pin/$activePin/books/uid-1/download',
                },
                {
                  'bookUid': 'uid-2',
                  'libraryName': 'Calibre',
                  'calibreId': 2,
                  'title': 'Täällä Pohjantähden alla',
                  'authors': ['Väinö Linna'],
                  'tags': [],
                  'format': 'pdf',
                  'targetFileName': 'Väinö Linna - Täällä Pohjantähden alla.pdf',
                  'fileSize': pdfBytes.length,
                  'sha256': pdfSha,
                  'reason': 'NEW',
                  'downloadPath': '/api/v1/pin/$activePin/books/uid-2/download',
                },
              ],
            }),
          );
        await request.response.close();
      } else if (path == '/api/v1/pin/$activePin/books/uid-1/download') {
        request.response
          ..statusCode = 200
          ..headers.set('X-File-Sha256', epubSha)
          ..add(epubBytes);
        await request.response.close();
      } else if (path == '/api/v1/pin/$activePin/books/uid-2/download') {
        request.response
          ..statusCode = 200
          ..headers.set('X-File-Sha256', pdfSha)
          ..add(pdfBytes);
        await request.response.close();
      } else if (path == '/api/v1/pin/$activePin/clients/device-uuid-test-1/ack') {
        final body = jsonDecode(await utf8.decoder.bind(request).join()) as Map<String, dynamic>;
        expect(body['status'], 'OK');
        ackedUids.add(body['bookUid'] as String);
        request.response
          ..statusCode = 200
          ..headers.contentType = ContentType.json
          ..write(jsonEncode({'recorded': true, 'bookUid': body['bookUid']}));
        await request.response.close();
      } else if (path == '/api/v1/pin/$activePin/clients/device-uuid-test-1/sync/complete') {
        completed = true;
        request.response
          ..statusCode = 200
          ..headers.contentType = ContentType.json
          ..write(jsonEncode({'completed': true, 'pinRotated': true}));
        await request.response.close();
      } else {
        request.response.statusCode = 404;
        await request.response.close();
      }
    });

    final apiClient = ServerApiClient();
    addTearDown(apiClient.close);

    final storage = DirectDirectoryBookStorage(
      stagingDirectoryProvider: () async => stagingRoot,
    );
    final metadataStore = MetadataStore(
      directoryProvider: () async => appMetaDir,
    );
    final engine = SyncEngine(
      apiClient: apiClient,
      storageService: storage,
      metadataStore: metadataStore,
    );

    final result = await engine.synchronize(
      settings: buildSettings(server.port),
      oneTimePin: activePin,
    );

    expect(result.totalOffered, 2);
    expect(result.downloadedCount, 2);
    expect(result.failedCount, 0);
    expect(ackedUids, ['uid-1', 'uid-2']);
    expect(completed, isTrue);

    // /Books must contain both book files AND the centralized calibre_metadata.json (no .tmp leftovers)
    final savedFiles = booksDir.listSync().map((e) => p.basename(e.path)).toSet();
    expect(
      savedFiles,
      {
        'Mika Waltari - Sinuhe egyptiläinen.epub',
        'Väinö Linna - Täällä Pohjantähden alla.pdf',
        'calibre_metadata.json',
      },
    );

    // Inspect centralized /Books/calibre_metadata.json schema for external reader apps
    final externalCatalogFile = File(p.join(booksDir.path, 'calibre_metadata.json'));
    final externalCatalog =
        jsonDecode(await externalCatalogFile.readAsString()) as Map<String, dynamic>;
    expect(externalCatalog['schemaVersion'], 1);
    expect(externalCatalog['bookCount'], 2);
    final byName = externalCatalog['booksByFileName'] as Map<String, dynamic>;
    final sinuheMeta =
        byName['Mika Waltari - Sinuhe egyptiläinen.epub'] as Map<String, dynamic>;
    expect(sinuheMeta['title'], 'Sinuhe egyptiläinen');
    expect(sinuheMeta['publisher'], 'WSOY');
    expect(sinuheMeta['description'], 'Historiallinen romaani');
    expect(sinuheMeta['languages'], ['fin']);
    expect((sinuheMeta['identifiers'] as Map<String, dynamic>)['isbn'], '9789510345678');
    expect(sinuheMeta['rating'], 5.0);

    // Metadata must also be persisted in the app's private directory
    final metaFile = File(p.join(appMetaDir.path, 'synced_books_metadata.json'));
    expect(await metaFile.exists(), isTrue);
    expect(metadataStore.books.length, 2);
  });

  test('rejects checksum mismatch without writing corrupted file or sending OK ACK', () async {
    const activePin = '998877';
    final ackStatuses = <String>[];

    final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    addTearDown(() => server.close(force: true));

    server.listen((request) async {
      final path = request.uri.path;
      if (path.endsWith('/sync')) {
        request.response
          ..statusCode = 200
          ..headers.contentType = ContentType.json
          ..write(
            jsonEncode({
              'syncId': 'sync-bad-sha',
              'pinRotated': false,
              'items': [
                {
                  'bookUid': 'uid-corrupt',
                  'libraryName': 'Calibre',
                  'calibreId': 9,
                  'title': 'Corrupt Book',
                  'authors': ['Author'],
                  'tags': [],
                  'format': 'epub',
                  'targetFileName': 'Author - Corrupt Book.epub',
                  'fileSize': 12,
                  'sha256': '0000000000000000000000000000000000000000000000000000000000000000',
                  'reason': 'NEW',
                  'downloadPath': '/api/v1/pin/$activePin/books/uid-corrupt/download',
                },
              ],
            }),
          );
        await request.response.close();
      } else if (path.endsWith('/download')) {
        request.response
          ..statusCode = 200
          ..add(utf8.encode('CORRUPTED-PAYLOAD'));
        await request.response.close();
      } else if (path.endsWith('/ack')) {
        final body = jsonDecode(await utf8.decoder.bind(request).join()) as Map<String, dynamic>;
        ackStatuses.add(body['status'] as String);
        request.response
          ..statusCode = 200
          ..headers.contentType = ContentType.json
          ..write(jsonEncode({'recorded': false, 'bookUid': 'uid-corrupt'}));
        await request.response.close();
      } else {
        request.response
          ..statusCode = 200
          ..headers.contentType = ContentType.json
          ..write(jsonEncode({'completed': true, 'pinRotated': true}));
        await request.response.close();
      }
    });

    final apiClient = ServerApiClient();
    addTearDown(apiClient.close);

    final engine = SyncEngine(
      apiClient: apiClient,
      storageService: DirectDirectoryBookStorage(
        stagingDirectoryProvider: () async => stagingRoot,
      ),
      metadataStore: MetadataStore(directoryProvider: () async => appMetaDir),
    );

    final result = await engine.synchronize(
      settings: buildSettings(server.port),
      oneTimePin: activePin,
    );

    expect(result.downloadedCount, 0);
    expect(result.failedCount, 1);
    expect(ackStatuses, ['FAILED']);
    expect(booksDir.listSync(), isEmpty);
  });

  test('throws InvalidPinException on 401 Unauthorized', () async {
    final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    addTearDown(() => server.close(force: true));

    server.listen((request) async {
      request.response
        ..statusCode = 401
        ..headers.contentType = ContentType.json
        ..write(jsonEncode({'error': 'INVALID_PIN', 'message': 'Invalid PIN'}));
      await request.response.close();
    });

    final apiClient = ServerApiClient();
    addTearDown(apiClient.close);

    final engine = SyncEngine(
      apiClient: apiClient,
      storageService: DirectDirectoryBookStorage(
        stagingDirectoryProvider: () async => stagingRoot,
      ),
      metadataStore: MetadataStore(directoryProvider: () async => appMetaDir),
    );

    await expectLater(
      () => engine.synchronize(
        settings: buildSettings(server.port),
        oneTimePin: '111111',
      ),
      throwsA(isA<InvalidPinException>()),
    );
  });

  test('stops cleanly when cancelled after first book and still sends completeSync', () async {
    const activePin = '555666';
    final bytes1 = utf8.encode('BOOK-ONE-CONTENT');
    final sha1 = sha256.convert(bytes1).toString();
    final acked = <String>[];
    var completed = false;

    final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    addTearDown(() => server.close(force: true));

    server.listen((request) async {
      final path = request.uri.path;
      if (path.endsWith('/sync')) {
        request.response
          ..statusCode = 200
          ..headers.contentType = ContentType.json
          ..write(
            jsonEncode({
              'syncId': 'sync-cancel',
              'pinRotated': false,
              'totalSharedCount': 10,
              'alreadyDeliveredCount': 8,
              'items': [
                {
                  'bookUid': 'uid-a',
                  'libraryName': 'Calibre',
                  'calibreId': 1,
                  'title': 'Book A',
                  'authors': ['Author A'],
                  'tags': [],
                  'format': 'epub',
                  'targetFileName': 'Author A - Book A.epub',
                  'fileSize': bytes1.length,
                  'sha256': sha1,
                  'reason': 'NEW',
                  'downloadPath': '/api/v1/pin/$activePin/books/uid-a/download',
                },
                {
                  'bookUid': 'uid-b',
                  'libraryName': 'Calibre',
                  'calibreId': 2,
                  'title': 'Book B',
                  'authors': ['Author B'],
                  'tags': [],
                  'format': 'epub',
                  'targetFileName': 'Author B - Book B.epub',
                  'fileSize': bytes1.length,
                  'sha256': sha1,
                  'reason': 'NEW',
                  'downloadPath': '/api/v1/pin/$activePin/books/uid-b/download',
                },
              ],
            }),
          );
        await request.response.close();
      } else if (path.endsWith('/download')) {
        expect(request.headers.value('accept-encoding'), 'identity');
        request.response
          ..statusCode = 200
          ..add(bytes1);
        await request.response.close();
      } else if (path.endsWith('/ack')) {
        final body = jsonDecode(await utf8.decoder.bind(request).join()) as Map<String, dynamic>;
        acked.add(body['bookUid'] as String);
        request.response
          ..statusCode = 200
          ..headers.contentType = ContentType.json
          ..write(jsonEncode({'recorded': true, 'bookUid': body['bookUid']}));
        await request.response.close();
      } else {
        completed = true;
        request.response
          ..statusCode = 200
          ..headers.contentType = ContentType.json
          ..write(jsonEncode({'completed': true, 'pinRotated': true}));
        await request.response.close();
      }
    });

    final apiClient = ServerApiClient();
    addTearDown(apiClient.close);

    final engine = SyncEngine(
      apiClient: apiClient,
      storageService: DirectDirectoryBookStorage(
        stagingDirectoryProvider: () async => stagingRoot,
      ),
      metadataStore: MetadataStore(directoryProvider: () async => appMetaDir),
    );

    var cancelNow = false;
    final result = await engine.synchronize(
      settings: buildSettings(server.port),
      oneTimePin: activePin,
      isCancelled: () => cancelNow,
      onProgress: (prog) {
        if (prog.currentIndex == 1) {
          // Request cancel while downloading book 1 -> stops before book 2
          cancelNow = true;
        }
      },
    );

    expect(result.cancelled, isTrue);
    expect(result.downloadedCount, 1);
    expect(result.alreadyDeliveredCount, 8);
    expect(result.totalSharedCount, 10);
    expect(acked, ['uid-a']);
    expect(completed, isTrue);
  });

  test('handles METADATA_UPDATED without downloading binary when book exists in /Books', () async {
    const activePin = '777888';
    var downloadCalled = false;
    final acked = <String>[];

    // Pre-create the book file physically inside /Books so METADATA_UPDATED fast path is valid
    final existingBookFile = File(p.join(booksDir.path, 'Mika Waltari - Korjattu otsikko.pdf'));
    await existingBookFile.writeAsString('%PDF-1.4 EXISTING-BOOK');

    final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    addTearDown(() => server.close(force: true));

    server.listen((request) async {
      final path = request.uri.path;
      if (path.endsWith('/sync')) {
        final reqBody = jsonDecode(await utf8.decoder.bind(request).join()) as Map<String, dynamic>;
        expect(reqBody['inventoryVerified'], isTrue);
        expect(reqBody['existingFileNames'], contains('Mika Waltari - Korjattu otsikko.pdf'));
        request.response
          ..statusCode = 200
          ..headers.contentType = ContentType.json
          ..write(
            jsonEncode({
              'syncId': 'sync-meta-only',
              'pinRotated': false,
              'totalSharedCount': 1,
              'alreadyDeliveredCount': 0,
              'items': [
                {
                  'bookUid': 'uid-meta',
                  'libraryName': 'Calibre',
                  'calibreId': 42,
                  'title': 'Korjattu otsikko',
                  'authors': ['Mika Waltari'],
                  'tags': ['Korjattu'],
                  'description': 'Täydennetty kuvaus',
                  'publisher': 'WSOY',
                  'languages': ['fin'],
                  'identifiers': {'isbn': '9789510000001'},
                  'rating': 4.5,
                  'hasCover': true,
                  'format': 'pdf',
                  'targetFileName': 'Mika Waltari - Korjattu otsikko.pdf',
                  'fileSize': 12345,
                  'sha256': 'existing-file-sha',
                  'metadataSha256': 'new-meta-sha',
                  'reason': 'METADATA_UPDATED',
                  'downloadPath': '/api/v1/pin/$activePin/books/uid-meta/download',
                },
              ],
            }),
          );
        await request.response.close();
      } else if (path.endsWith('/download')) {
        downloadCalled = true;
        request.response.statusCode = 500;
        await request.response.close();
      } else if (path.endsWith('/ack')) {
        final body = jsonDecode(await utf8.decoder.bind(request).join()) as Map<String, dynamic>;
        expect(body['metadataSha256'], 'new-meta-sha');
        acked.add(body['bookUid'] as String);
        request.response
          ..statusCode = 200
          ..headers.contentType = ContentType.json
          ..write(jsonEncode({'recorded': true, 'bookUid': body['bookUid']}));
        await request.response.close();
      } else {
        request.response
          ..statusCode = 200
          ..headers.contentType = ContentType.json
          ..write(jsonEncode({'completed': true, 'pinRotated': true}));
        await request.response.close();
      }
    });

    final apiClient = ServerApiClient();
    addTearDown(apiClient.close);

    final engine = SyncEngine(
      apiClient: apiClient,
      storageService: DirectDirectoryBookStorage(
        stagingDirectoryProvider: () async => stagingRoot,
      ),
      metadataStore: MetadataStore(directoryProvider: () async => appMetaDir),
    );

    final result = await engine.synchronize(
      settings: buildSettings(server.port),
      oneTimePin: activePin,
    );

    expect(downloadCalled, isFalse);
    expect(result.downloadedCount, 0);
    expect(result.metadataOnlyUpdatedCount, 1);
    expect(result.failedCount, 0);
    expect(acked, ['uid-meta']);

    final catalogFile = File(p.join(booksDir.path, 'calibre_metadata.json'));
    expect(await catalogFile.exists(), isTrue);
    final catalog = jsonDecode(await catalogFile.readAsString()) as Map<String, dynamic>;
    final entry = (catalog['booksByFileName']
        as Map<String, dynamic>)['Mika Waltari - Korjattu otsikko.pdf'] as Map<String, dynamic>;
    expect(entry['description'], 'Täydennetty kuvaus');
    expect(entry['metadataSha256'], 'new-meta-sha');
  });

  test('re-downloads full book binary when file is missing from /Books even if server says METADATA_UPDATED', () async {
    const activePin = '112233';
    final bookBytes = utf8.encode('%PDF-1.4 REDOWNLOADED-BOOK-BYTES');
    final bookSha = sha256.convert(bookBytes).toString();
    var downloadCalled = false;

    final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    addTearDown(() => server.close(force: true));

    server.listen((request) async {
      final path = request.uri.path;
      if (path.endsWith('/sync')) {
        final reqBody = jsonDecode(await utf8.decoder.bind(request).join()) as Map<String, dynamic>;
        expect(reqBody['inventoryVerified'], isTrue);
        expect(reqBody['existingFileNames'], isEmpty);
        request.response
          ..statusCode = 200
          ..headers.contentType = ContentType.json
          ..write(
            jsonEncode({
              'syncId': 'sync-missing-on-disk',
              'pinRotated': false,
              'totalSharedCount': 1,
              'alreadyDeliveredCount': 0,
              'items': [
                {
                  'bookUid': 'uid-deleted',
                  'libraryName': 'Calibre',
                  'calibreId': 77,
                  'title': 'Poistettu kirja',
                  'authors': ['Kirjailija'],
                  'tags': [],
                  'format': 'pdf',
                  'targetFileName': 'Kirjailija - Poistettu kirja.pdf',
                  'fileSize': bookBytes.length,
                  'sha256': bookSha,
                  'metadataSha256': 'meta-sha-77',
                  'reason': 'METADATA_UPDATED',
                  'downloadPath': '/api/v1/pin/$activePin/books/uid-deleted/download',
                },
              ],
            }),
          );
        await request.response.close();
      } else if (path.endsWith('/download')) {
        downloadCalled = true;
        request.response
          ..statusCode = 200
          ..add(bookBytes);
        await request.response.close();
      } else if (path.endsWith('/ack')) {
        request.response
          ..statusCode = 200
          ..headers.contentType = ContentType.json
          ..write(jsonEncode({'recorded': true, 'bookUid': 'uid-deleted'}));
        await request.response.close();
      } else {
        request.response
          ..statusCode = 200
          ..headers.contentType = ContentType.json
          ..write(jsonEncode({'completed': true, 'pinRotated': true}));
        await request.response.close();
      }
    });

    final apiClient = ServerApiClient();
    addTearDown(apiClient.close);

    final engine = SyncEngine(
      apiClient: apiClient,
      storageService: DirectDirectoryBookStorage(
        stagingDirectoryProvider: () async => stagingRoot,
      ),
      metadataStore: MetadataStore(directoryProvider: () async => appMetaDir),
    );

    final result = await engine.synchronize(
      settings: buildSettings(server.port),
      oneTimePin: activePin,
    );

    expect(downloadCalled, isTrue);
    expect(result.downloadedCount, 1);
    expect(result.metadataOnlyUpdatedCount, 0);
    expect(result.failedCount, 0);

    final restoredFile = File(p.join(booksDir.path, 'Kirjailija - Poistettu kirja.pdf'));
    expect(await restoredFile.exists(), isTrue);
    expect(await restoredFile.readAsBytes(), bookBytes);
  });
}
