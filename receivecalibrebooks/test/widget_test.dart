import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:receivecalibrebooks/app.dart';
import 'package:receivecalibrebooks/models/app_settings.dart';
import 'package:receivecalibrebooks/services/book_storage_service.dart';
import 'package:receivecalibrebooks/services/metadata_store.dart';
import 'package:receivecalibrebooks/services/server_api_client.dart';
import 'package:receivecalibrebooks/services/settings_repository.dart';
import 'package:receivecalibrebooks/services/sync_engine.dart';
import 'package:receivecalibrebooks/ui/sync_controller.dart';

class _InMemorySettingsRepository extends SettingsRepository {
  AppSettings _stored = const AppSettings(
    serverHost: '127.0.0.1',
    serverPort: 8080,
    storageMode: StorageMode.directBooks,
    booksDirectory: '/Books',
    deviceName: 'TestDevice',
    clientId: 'test-client-id',
    languageCode: 'fi',
  );

  @override
  Future<AppSettings> load() async => _stored;

  @override
  Future<void> save(AppSettings settings) async {
    _stored = settings;
  }
}

class _InMemoryMetadataStore extends MetadataStore {
  @override
  Future<void> load() async {}
}

void main() {
  testWidgets('renders Finnish UI by default and toggles to English', (WidgetTester tester) async {
    final mockHttp = MockClient((request) async {
      return http.Response(
        jsonEncode({
          'status': 'ok',
          'apiVersion': 1,
          'serverName': 'TestCalibreServer',
        }),
        200,
        headers: {'content-type': 'application/json'},
      );
    });

    final apiClient = ServerApiClient(httpClient: mockHttp);
    final storage = DirectDirectoryBookStorage();
    final metadataStore = _InMemoryMetadataStore();

    final controller = SyncController(
      settingsRepository: _InMemorySettingsRepository(),
      metadataStore: metadataStore,
      storageService: storage,
      apiClient: apiClient,
      syncEngine: SyncEngine(
        apiClient: apiClient,
        storageService: storage,
        metadataStore: metadataStore,
      ),
    );
    addTearDown(controller.dispose);

    await controller.initialize();

    await tester.pumpWidget(ReceiveCalibreBooksApp(controller: controller));
    await tester.pumpAndSettle();

    expect(find.text('Kertakäyttöinen PIN-koodi'), findsOneWidget);
    expect(find.text('Hae ja synkronoi kirjat'), findsOneWidget);
    expect(find.text('Palvelin tavoitettavissa (TestCalibreServer)'), findsOneWidget);

    // Switch language to English via language menu
    await tester.tap(find.text('FI'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('English'));
    await tester.pumpAndSettle();

    expect(find.text('One-Time Sync PIN'), findsOneWidget);
    expect(find.text('Fetch & Sync Books'), findsOneWidget);

    // Open Help screen and verify English guide renders
    await tester.tap(find.byTooltip('User Guide'));
    await tester.pumpAndSettle();

    expect(find.text('User Guide'), findsOneWidget);
    expect(find.text('1. Purpose'), findsOneWidget);

    // Switch to German directly from Help screen
    await tester.tap(find.text('EN'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Deutsch'));
    await tester.pumpAndSettle();

    expect(find.text('Benutzerhandbuch'), findsOneWidget);
    expect(find.text('1. Zweck'), findsOneWidget);

    // Switch back to Finnish from Help screen
    await tester.tap(find.text('DE'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Suomi'));
    await tester.pumpAndSettle();

    expect(find.text('Käyttöohje'), findsOneWidget);
    expect(find.text('1. Tarkoitus'), findsOneWidget);
  });
}
