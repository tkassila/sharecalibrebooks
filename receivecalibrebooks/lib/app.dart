import 'package:material_ui/material_ui.dart';

import 'services/book_storage_service.dart';
import 'services/metadata_store.dart';
import 'services/server_api_client.dart';
import 'services/settings_repository.dart';
import 'services/sync_engine.dart';
import 'ui/home_screen.dart';
import 'ui/sync_controller.dart';

/// Root Flutter widget for ReceiveCalibreBooks.
class ReceiveCalibreBooksApp extends StatefulWidget {
  const ReceiveCalibreBooksApp({super.key, this.controller});

  final SyncController? controller;

  @override
  State<ReceiveCalibreBooksApp> createState() => _ReceiveCalibreBooksAppState();
}

class _ReceiveCalibreBooksAppState extends State<ReceiveCalibreBooksApp> {
  late final SyncController _controller;
  late final bool _ownsController;

  @override
  void initState() {
    super.initState();
    if (widget.controller != null) {
      _controller = widget.controller!;
      _ownsController = false;
    } else {
      final apiClient = ServerApiClient();
      final storageService = AndroidPlatformBookStorage();
      final metadataStore = MetadataStore();
      _controller = SyncController(
        settingsRepository: SettingsRepository(),
        metadataStore: metadataStore,
        storageService: storageService,
        apiClient: apiClient,
        syncEngine: SyncEngine(
          apiClient: apiClient,
          storageService: storageService,
          metadataStore: metadataStore,
        ),
      );
      _ownsController = true;
      _controller.initialize();
    }
  }

  @override
  void dispose() {
    if (_ownsController) {
      _controller.dispose();
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'ReceiveCalibreBooks',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        colorScheme: ColorScheme.fromSeed(seedColor: const Color(0xFF2563EB)),
        useMaterial3: true,
      ),
      home: HomeScreen(controller: _controller),
    );
  }
}
