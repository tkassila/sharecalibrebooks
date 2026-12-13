import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';

import '../l10n/app_strings.dart';
import '../models/app_settings.dart';
import 'sync_controller.dart';

/// Settings screen for configuring server IP/port, /Books vs. Android SAF storage,
/// device display name, persistent clientId, and FI/EN UI language.
class SettingsScreen extends StatefulWidget {
  const SettingsScreen({super.key, required this.controller});

  final SyncController controller;

  @override
  State<SettingsScreen> createState() => _SettingsScreenState();
}

class _SettingsScreenState extends State<SettingsScreen> {
  late final TextEditingController _hostController;
  late final TextEditingController _portController;
  late final TextEditingController _booksDirController;
  late final TextEditingController _deviceNameController;
  late StorageMode _storageMode;
  late String _languageCode;

  @override
  void initState() {
    super.initState();
    final current = widget.controller.settings;
    _hostController = TextEditingController(text: current.serverHost);
    _portController = TextEditingController(text: current.serverPort.toString());
    _booksDirController = TextEditingController(text: current.booksDirectory);
    _deviceNameController = TextEditingController(text: current.deviceName);
    _storageMode = current.storageMode;
    _languageCode = current.languageCode;
  }

  @override
  void dispose() {
    _hostController.dispose();
    _portController.dispose();
    _booksDirController.dispose();
    _deviceNameController.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    final parsedPort = int.tryParse(_portController.text.trim()) ?? AppSettings.defaultPort;
    final clampedPort = parsedPort.clamp(1, 65535);
    final updated = widget.controller.settings.copyWith(
      serverHost: _hostController.text.trim().isEmpty
          ? AppSettings.defaultHost
          : _hostController.text.trim(),
      serverPort: clampedPort,
      storageMode: _storageMode,
      booksDirectory: _booksDirController.text.trim().isEmpty
          ? AppSettings.defaultBooksDirectory
          : _booksDirController.text.trim(),
      deviceName: _deviceNameController.text.trim().isEmpty
          ? 'Android'
          : _deviceNameController.text.trim(),
      languageCode: _languageCode,
    );

    await widget.controller.updateSettings(updated);
    if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(widget.controller.strings.settingsSaved)),
      );
      Navigator.of(context).pop();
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
          appBar: AppBar(title: Text(s.settingsTitle)),
          body: ListView(
            padding: const EdgeInsets.all(16),
            children: [
              Text(s.serverSection, style: Theme.of(context).textTheme.titleMedium),
              const SizedBox(height: 8),
              TextField(
                controller: _hostController,
                decoration: InputDecoration(
                  labelText: s.serverHostLabel,
                  border: const OutlineInputBorder(),
                ),
              ),
              const SizedBox(height: 12),
              TextField(
                controller: _portController,
                keyboardType: TextInputType.number,
                inputFormatters: [FilteringTextInputFormatter.digitsOnly],
                decoration: InputDecoration(
                  labelText: s.serverPortLabel,
                  border: const OutlineInputBorder(),
                ),
              ),
              const SizedBox(height: 20),
              Text(s.storageSection, style: Theme.of(context).textTheme.titleMedium),
              const SizedBox(height: 8),
              SegmentedButton<StorageMode>(
                segments: [
                  ButtonSegment(
                    value: StorageMode.directBooks,
                    label: Text(s.storageModeDirect),
                    icon: const Icon(Icons.folder),
                  ),
                  ButtonSegment(
                    value: StorageMode.safTree,
                    label: Text(s.storageModeSaf),
                    icon: const Icon(Icons.folder_open),
                  ),
                ],
                selected: {_storageMode},
                onSelectionChanged: (selection) {
                  setState(() => _storageMode = selection.first);
                },
              ),
              const SizedBox(height: 12),
              if (_storageMode == StorageMode.directBooks) ...[
                TextField(
                  controller: _booksDirController,
                  decoration: InputDecoration(
                    labelText: s.booksFolderPathLabel,
                    border: const OutlineInputBorder(),
                  ),
                ),
                const SizedBox(height: 8),
                OutlinedButton.icon(
                  onPressed: ctrl.requestDirectPermission,
                  icon: const Icon(Icons.verified_user),
                  label: Text(s.grantStoragePermission),
                ),
              ] else ...[
                ListTile(
                  contentPadding: EdgeInsets.zero,
                  title: Text(
                    ctrl.settings.safDisplayName ??
                        ctrl.settings.safTreeUri ??
                        s.safFolderNotSelected,
                  ),
                  trailing: FilledButton.tonal(
                    onPressed: ctrl.pickSafFolder,
                    child: Text(s.chooseSafFolder),
                  ),
                ),
              ],
              const SizedBox(height: 20),
              Text(s.deviceSection, style: Theme.of(context).textTheme.titleMedium),
              const SizedBox(height: 8),
              TextField(
                controller: _deviceNameController,
                decoration: InputDecoration(
                  labelText: s.deviceNameLabel,
                  border: const OutlineInputBorder(),
                ),
              ),
              if (ctrl.settings.deviceModel != null &&
                  ctrl.settings.deviceModel!.isNotEmpty) ...[
                const SizedBox(height: 12),
                InputDecorator(
                  decoration: InputDecoration(
                    labelText: s.deviceModelLabel,
                    border: const OutlineInputBorder(),
                  ),
                  child: SelectableText(ctrl.settings.deviceModel!),
                ),
              ],
              const SizedBox(height: 12),
              InputDecorator(
                decoration: InputDecoration(
                  labelText: s.clientIdLabel,
                  border: const OutlineInputBorder(),
                ),
                child: SelectableText(ctrl.settings.clientId),
              ),
              const SizedBox(height: 12),
              DropdownButtonFormField<String>(
                initialValue: _languageCode,
                decoration: InputDecoration(
                  labelText: s.languageLabel,
                  border: const OutlineInputBorder(),
                ),
                items: AppStrings.supportedLanguages
                    .map(
                      (lang) => DropdownMenuItem<String>(
                        value: lang.$1,
                        child: Text(lang.$2),
                      ),
                    )
                    .toList(),
                onChanged: (value) {
                  if (value != null) {
                    setState(() => _languageCode = value);
                    ctrl.setLanguage(value);
                  }
                },
              ),
              const SizedBox(height: 24),
              FilledButton.icon(
                onPressed: _save,
                icon: const Icon(Icons.save),
                label: Text(s.saveSettings),
              ),
            ],
          ),
        );
      },
    );
  }
}
