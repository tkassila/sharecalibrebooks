import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';

import '../models/app_settings.dart';
import '../l10n/app_strings.dart';
import 'help_screen.dart';
import 'settings_screen.dart';
import 'sync_controller.dart';

/// Main screen for entering the server's one-time PIN, syncing books into /Books or SAF,
/// viewing private app metadata for synced books, and inspecting live logs.
class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key, required this.controller});

  final SyncController controller;

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> {
  final TextEditingController _pinController = TextEditingController();
  final ScrollController _logScrollController = ScrollController();

  @override
  void dispose() {
    _pinController.dispose();
    _logScrollController.dispose();
    super.dispose();
  }

  Future<void> _startSync() async {
    final pin = _pinController.text.trim();
    await widget.controller.runSync(pin);
    // Always clear one-time PIN after attempt so the user enters a fresh PIN next time
    if (mounted) {
      _pinController.clear();
    }
  }

  Future<void> _openSettings() async {
    await Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => SettingsScreen(controller: widget.controller),
      ),
    );
    if (mounted) {
      await widget.controller.checkServerHealth();
    }
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: widget.controller,
      builder: (context, _) {
        final ctrl = widget.controller;
        final s = ctrl.strings;

        return Scaffold(
          appBar: AppBar(
            title: Text(s.appTitle),
            actions: [
              PopupMenuButton<String>(
                tooltip: s.languageLabel,
                onSelected: ctrl.setLanguage,
                itemBuilder: (_) => AppStrings.supportedLanguages
                    .map(
                      (lang) => PopupMenuItem<String>(
                        value: lang.$1,
                        child: Text(lang.$2),
                      ),
                    )
                    .toList(),
                child: Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
                  child: Text(
                    ctrl.settings.languageCode.toUpperCase(),
                    style: const TextStyle(fontWeight: FontWeight.bold),
                  ),
                ),
              ),
              IconButton(
                tooltip: s.helpTitle,
                icon: const Icon(Icons.help_outline),
                onPressed: () {
                  Navigator.of(context).push(
                    MaterialPageRoute<void>(
                      builder: (_) => HelpScreen(controller: widget.controller),
                    ),
                  );
                },
              ),
              IconButton(
                tooltip: s.settingsTitle,
                icon: const Icon(Icons.settings),
                onPressed: _openSettings,
              ),
            ],
          ),
          body: !ctrl.initialized
              ? const Center(child: CircularProgressIndicator())
              : ListView(
                  padding: const EdgeInsets.all(16),
                  children: [
                    _buildConnectionCard(context, ctrl),
                    const SizedBox(height: 12),
                    _buildPinAndSyncCard(context, ctrl),
                    const SizedBox(height: 12),
                    _buildSyncedBooksCard(context, ctrl),
                    const SizedBox(height: 12),
                    _buildLogCard(context, ctrl),
                  ],
                ),
        );
      },
    );
  }

  Widget _buildConnectionCard(BuildContext context, SyncController ctrl) {
    final s = ctrl.strings;
    final (IconData icon, Color color, String label) = switch (ctrl.connectionState) {
      ServerConnectionState.reachable => (
          Icons.check_circle,
          Colors.green.shade700,
          '${s.serverReachable}${ctrl.serverName != null ? ' (${ctrl.serverName})' : ''}',
        ),
      ServerConnectionState.checking => (
          Icons.sync,
          Colors.blue.shade700,
          s.checkingServer,
        ),
      ServerConnectionState.unreachable => (
          Icons.error_outline,
          Colors.red.shade700,
          s.serverUnreachable,
        ),
      ServerConnectionState.unknown => (
          Icons.help_outline,
          Colors.grey.shade700,
          ctrl.settings.displayBaseUrl,
        ),
    };

    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Icon(icon, color: color),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    label,
                    style: TextStyle(fontWeight: FontWeight.w600, color: color),
                  ),
                ),
                OutlinedButton(
                  onPressed: ctrl.isSyncing ? null : ctrl.checkServerHealth,
                  child: Text(s.testConnection),
                ),
              ],
            ),
            const SizedBox(height: 8),
            Text(
              '${s.serverSection}: ${ctrl.settings.displayBaseUrl}',
              style: Theme.of(context).textTheme.bodySmall,
            ),
            Text(
              '${s.storageSection}: ${ctrl.settings.activeDestinationSummary}',
              style: Theme.of(context).textTheme.bodySmall,
            ),
            if (!ctrl.hasStoragePermission) ...[
              const SizedBox(height: 10),
              Row(
                children: [
                  Icon(Icons.warning_amber, color: Colors.orange.shade800, size: 20),
                  const SizedBox(width: 6),
                  Expanded(
                    child: Text(
                      ctrl.settings.storageMode == StorageMode.safTree
                          ? s.safFolderNotSelected
                          : s.permissionMissing,
                      style: TextStyle(color: Colors.orange.shade900),
                    ),
                  ),
                  FilledButton.tonal(
                    onPressed: ctrl.settings.storageMode == StorageMode.safTree
                        ? ctrl.pickSafFolder
                        : ctrl.requestDirectPermission,
                    child: Text(
                      ctrl.settings.storageMode == StorageMode.safTree
                          ? s.chooseSafFolder
                          : s.grantStoragePermission,
                    ),
                  ),
                ],
              ),
            ],
          ],
        ),
      ),
    );
  }

  Widget _buildPinAndSyncCard(BuildContext context, SyncController ctrl) {
    final s = ctrl.strings;
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(
              s.pinSection,
              style: Theme.of(context).textTheme.titleMedium,
            ),
            const SizedBox(height: 8),
            TextField(
              controller: _pinController,
              enabled: !ctrl.isSyncing,
              keyboardType: TextInputType.number,
              inputFormatters: [
                FilteringTextInputFormatter.digitsOnly,
                LengthLimitingTextInputFormatter(6),
              ],
              textAlign: TextAlign.center,
              style: const TextStyle(
                fontSize: 24,
                letterSpacing: 6,
                fontWeight: FontWeight.bold,
              ),
              decoration: InputDecoration(
                border: const OutlineInputBorder(),
                hintText: '------',
                helperText: s.pinHint,
              ),
              onSubmitted: (_) => _startSync(),
            ),
            const SizedBox(height: 12),
            Row(
              children: [
                Expanded(
                  child: FilledButton.icon(
                    onPressed: ctrl.isSyncing ? null : _startSync,
                    icon: ctrl.isSyncing
                        ? const SizedBox(
                            width: 18,
                            height: 18,
                            child: CircularProgressIndicator(strokeWidth: 2),
                          )
                        : const Icon(Icons.download),
                    label: Text(ctrl.isSyncing ? s.syncing : s.syncNow),
                  ),
                ),
                if (ctrl.isSyncing) ...[
                  const SizedBox(width: 8),
                  OutlinedButton.icon(
                    onPressed: ctrl.cancelRequested ? null : ctrl.requestCancelSync,
                    icon: const Icon(Icons.stop),
                    label: Text(s.cancelSync),
                  ),
                ],
              ],
            ),
            if (ctrl.progress != null) ...[
              const SizedBox(height: 12),
              LinearProgressIndicator(value: ctrl.progress!.fraction),
            ],
            if (ctrl.statusMessage != null) ...[
              const SizedBox(height: 8),
              Text(
                ctrl.statusMessage!,
                style: Theme.of(context).textTheme.bodyMedium,
              ),
            ],
            if (ctrl.lastError != null) ...[
              const SizedBox(height: 6),
              Text(
                ctrl.lastError!,
                style: TextStyle(
                  color: Colors.red.shade700,
                  fontSize: 12,
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }

  Widget _buildSyncedBooksCard(BuildContext context, SyncController ctrl) {
    final s = ctrl.strings;
    final books = ctrl.syncedBooks;
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              '${s.syncedBooksHeader} (${books.length})',
              style: Theme.of(context).textTheme.titleMedium,
            ),
            const SizedBox(height: 8),
            if (books.isEmpty)
              Text(s.noSyncedBooksYet)
            else
              ...books.take(25).map(
                    (book) => ListTile(
                      dense: true,
                      contentPadding: EdgeInsets.zero,
                      leading: Chip(
                        label: Text(book.format.toUpperCase()),
                        visualDensity: VisualDensity.compact,
                      ),
                      title: Text(book.title),
                      subtitle: Text(
                        '${book.authors.join(', ')} • ${book.targetFileName}',
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                      ),
                    ),
                  ),
          ],
        ),
      ),
    );
  }

  Widget _buildLogCard(BuildContext context, SyncController ctrl) {
    final s = ctrl.strings;
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    s.activityLogHeader,
                    style: Theme.of(context).textTheme.titleMedium,
                  ),
                ),
                TextButton(
                  onPressed: () => _openLogDialog(context, ctrl),
                  child: Text(s.openLog),
                ),
                TextButton(
                  onPressed: ctrl.logs.isEmpty ? null : ctrl.clearLogs,
                  child: Text(s.clearLog),
                ),
              ],
            ),
            const SizedBox(height: 4),
            Container(
              width: double.infinity,
              constraints: const BoxConstraints(maxHeight: 180),
              padding: const EdgeInsets.all(8),
              decoration: BoxDecoration(
                color: Theme.of(context).colorScheme.surfaceContainerHighest,
                borderRadius: BorderRadius.circular(8),
              ),
              child: Scrollbar(
                controller: _logScrollController,
                thumbVisibility: true,
                child: SingleChildScrollView(
                  controller: _logScrollController,
                  child: SelectableText(
                    ctrl.logs.isEmpty ? '-' : ctrl.logs.join('\n'),
                    style: const TextStyle(fontFamily: 'monospace', fontSize: 12),
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Future<void> _openLogDialog(BuildContext context, SyncController ctrl) async {
    final s = ctrl.strings;
    final dialogScrollController = ScrollController();
    final fullText = ctrl.logs.isEmpty ? '-' : ctrl.logs.join('\n');

    await showDialog<void>(
      context: context,
      builder: (dialogContext) {
        return AlertDialog(
          title: Text(s.activityLogHeader),
          content: SizedBox(
            width: double.maxFinite,
            height: 360,
            child: Container(
              padding: const EdgeInsets.all(10),
              decoration: BoxDecoration(
                color: Theme.of(dialogContext).colorScheme.surfaceContainerHighest,
                borderRadius: BorderRadius.circular(8),
              ),
              child: Scrollbar(
                controller: dialogScrollController,
                thumbVisibility: true,
                child: SingleChildScrollView(
                  controller: dialogScrollController,
                  child: SelectableText(
                    fullText,
                    style: const TextStyle(fontFamily: 'monospace', fontSize: 12),
                  ),
                ),
              ),
            ),
          ),
          actions: [
            TextButton.icon(
              onPressed: ctrl.logs.isEmpty
                  ? null
                  : () async {
                      await Clipboard.setData(ClipboardData(text: fullText));
                      if (dialogContext.mounted) {
                        ScaffoldMessenger.of(dialogContext).showSnackBar(
                          SnackBar(content: Text(s.logCopied)),
                        );
                      }
                    },
              icon: const Icon(Icons.copy, size: 18),
              label: Text(s.copyAll),
            ),
            FilledButton(
              onPressed: () => Navigator.of(dialogContext).pop(),
              child: Text(s.close),
            ),
          ],
        );
      },
    );
    dialogScrollController.dispose();
  }
}
