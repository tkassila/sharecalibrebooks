import 'package:material_ui/material_ui.dart';

import '../l10n/app_strings.dart';
import 'sync_controller.dart';

/// Bilingual (Finnish / English) user guide screen for ReceiveCalibreBooks.
class HelpScreen extends StatelessWidget {
  const HelpScreen({super.key, required this.controller});

  final SyncController controller;

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: controller,
      builder: (context, _) {
        final s = controller.strings;
        return Scaffold(
          appBar: AppBar(
            title: Text(s.helpTitle),
            actions: [
              PopupMenuButton<String>(
                tooltip: s.languageLabel,
                onSelected: controller.setLanguage,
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
                    controller.settings.languageCode.toUpperCase(),
                    style: const TextStyle(fontWeight: FontWeight.bold),
                  ),
                ),
              ),
            ],
          ),
          body: ListView.separated(
            padding: const EdgeInsets.all(16),
            itemCount: s.helpSections.length,
            separatorBuilder: (_, _) => const SizedBox(height: 10),
            itemBuilder: (context, index) {
              final (title, body) = s.helpSections[index];
              return Card(
                child: Padding(
                  padding: const EdgeInsets.all(16),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        title,
                        style: Theme.of(context).textTheme.titleMedium?.copyWith(
                              fontWeight: FontWeight.bold,
                            ),
                      ),
                      const SizedBox(height: 8),
                      Text(
                        body,
                        style: Theme.of(context).textTheme.bodyMedium?.copyWith(
                              height: 1.45,
                            ),
                      ),
                    ],
                  ),
                ),
              );
            },
          ),
        );
      },
    );
  }
}
