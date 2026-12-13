/// Localization strings for Finnish (default), English, German, Swedish,
/// French, and Spanish.
class AppStrings {
  const AppStrings(this.languageCode);

  final String languageCode;

  static const List<(String code, String label)> supportedLanguages = [
    ('fi', 'Suomi'),
    ('en', 'English'),
    ('de', 'Deutsch'),
    ('sv', 'Svenska'),
    ('fr', 'Français'),
    ('es', 'Español'),
  ];

  String _t({
    required String fi,
    required String en,
    required String de,
    required String sv,
    required String fr,
    required String es,
  }) =>
      switch (languageCode) {
        'en' => en,
        'de' => de,
        'sv' => sv,
        'fr' => fr,
        'es' => es,
        _ => fi,
      };

  String get appTitle => 'ReceiveCalibreBooks';

  String get syncTabTitle => _t(
        fi: 'Synkronointi',
        en: 'Sync',
        de: 'Synchronisieren',
        sv: 'Synkronisera',
        fr: 'Synchronisation',
        es: 'Sincronización',
      );

  String get settingsTitle => _t(
        fi: 'Asetukset',
        en: 'Settings',
        de: 'Einstellungen',
        sv: 'Inställningar',
        fr: 'Paramètres',
        es: 'Ajustes',
      );

  String get serverSection => _t(
        fi: 'Palvelinyhteys',
        en: 'Server Connection',
        de: 'Serververbindung',
        sv: 'Serveranslutning',
        fr: 'Connexion au serveur',
        es: 'Conexión al servidor',
      );

  String get serverHostLabel => _t(
        fi: 'Palvelimen IP / osoite',
        en: 'Server IP / Host',
        de: 'Server-IP / Host',
        sv: 'Server-IP / värd',
        fr: 'IP / Hôte du serveur',
        es: 'IP / Host del servidor',
      );

  String get serverPortLabel => _t(
        fi: 'Portti',
        en: 'Port',
        de: 'Port',
        sv: 'Port',
        fr: 'Port',
        es: 'Puerto',
      );

  String get testConnection => _t(
        fi: 'Testaa yhteys',
        en: 'Test Connection',
        de: 'Verbindung testen',
        sv: 'Testa anslutning',
        fr: 'Tester la connexion',
        es: 'Probar conexión',
      );

  String get serverReachable => _t(
        fi: 'Palvelin tavoitettavissa',
        en: 'Server reachable',
        de: 'Server erreichbar',
        sv: 'Servern nåbar',
        fr: 'Serveur accessible',
        es: 'Servidor accesible',
      );

  String get serverUnreachable => _t(
        fi: 'Palvelimeen ei saada yhteyttä',
        en: 'Server unreachable',
        de: 'Server nicht erreichbar',
        sv: 'Servern ej nåbar',
        fr: 'Serveur inaccessible',
        es: 'Servidor inaccesible',
      );

  String get checkingServer => _t(
        fi: 'Tarkistetaan yhteyttä...',
        en: 'Checking server...',
        de: 'Server wird geprüft...',
        sv: 'Kontrollerar server...',
        fr: 'Vérification du serveur...',
        es: 'Comprobando servidor...',
      );

  String get pinSection => _t(
        fi: 'Kertakäyttöinen PIN-koodi',
        en: 'One-Time Sync PIN',
        de: 'Einmal-Sync-PIN',
        sv: 'Engångs-PIN för synk',
        fr: 'Code PIN unique',
        es: 'PIN de un solo uso',
      );

  String get pinHint => _t(
        fi: 'Syötä JavaFX-palvelimen näyttämä 6-numeroinen PIN',
        en: 'Enter the 6-digit PIN shown on the JavaFX server',
        de: '6-stellige PIN vom JavaFX-Server eingeben',
        sv: 'Ange den 6-siffriga PIN-koden från JavaFX-servern',
        fr: 'Saisissez le code PIN à 6 chiffres du serveur JavaFX',
        es: 'Introduzca el PIN de 6 dígitos del servidor JavaFX',
      );

  String get pinRequiredError => _t(
        fi: 'Syötä palvelimen näyttämä 6-numeroinen PIN-koodi.',
        en: 'Enter a valid 6-digit PIN code from the server.',
        de: 'Geben Sie eine gültige 6-stellige PIN vom Server ein.',
        sv: 'Ange en giltig 6-siffrig PIN-kod från servern.',
        fr: 'Saisissez un code PIN valide à 6 chiffres du serveur.',
        es: 'Introduzca un código PIN válido de 6 dígitos del servidor.',
      );

  String get invalidPinError => _t(
        fi: 'Virheellinen tai vanhentunut PIN. Tarkista uusi PIN palvelimelta.',
        en: 'Invalid or expired PIN. Check the new PIN on the server.',
        de: 'Ungültige oder abgelaufene PIN. Neue PIN auf dem Server prüfen.',
        sv: 'Ogiltig eller utgången PIN. Kontrollera ny PIN på servern.',
        fr: 'PIN invalide ou expiré. Vérifiez le nouveau PIN sur le serveur.',
        es: 'PIN inválido o caducado. Compruebe el nuevo PIN en el servidor.',
      );

  String get syncNow => _t(
        fi: 'Hae ja synkronoi kirjat',
        en: 'Fetch & Sync Books',
        de: 'Bücher abrufen & synchronisieren',
        sv: 'Hämta och synka böcker',
        fr: 'Récupérer et synchroniser',
        es: 'Obtener y sincronizar libros',
      );

  String get syncing => _t(
        fi: 'Synkronoidaan...',
        en: 'Syncing...',
        de: 'Synchronisiere...',
        sv: 'Synkroniserar...',
        fr: 'Synchronisation...',
        es: 'Sincronizando...',
      );

  String get cancelSync => _t(
        fi: 'Keskeytä',
        en: 'Stop Sync',
        de: 'Abbrechen',
        sv: 'Avbryt',
        fr: 'Arrêter',
        es: 'Detener',
      );

  String get cancellingSync => _t(
        fi: 'Keskeytetään tämän kirjan jälkeen...',
        en: 'Stopping after current book...',
        de: 'Stoppe nach aktuellem Buch...',
        sv: 'Stoppar efter aktuell bok...',
        fr: 'Arrêt après le livre en cours...',
        es: 'Deteniendo tras el libro actual...',
      );

  String get noNewBooks => _t(
        fi: 'Ajan tasalla — ei uusia tai päivittyneitä kirjoja.',
        en: 'Up to date — no new or updated books to download.',
        de: 'Aktuell — keine neuen oder aktualisierten Bücher.',
        sv: 'Uppdaterad — inga nya eller ändrade böcker att hämta.',
        fr: 'À jour — aucun livre nouveau ou mis à jour.',
        es: 'Al día — no hay libros nuevos ni actualizados.',
      );

  String syncSummary(
    int downloaded,
    int failed, {
    int metadataOnly = 0,
    bool cancelled = false,
  }) {
    return switch (languageCode) {
      'en' => () {
          final m = metadataOnly > 0 ? ', $metadataOnly metadata updated' : '';
          return cancelled
              ? 'Sync stopped: $downloaded saved$m, $failed failed.'
              : 'Sync complete: $downloaded saved$m, $failed failed.';
        }(),
      'de' => () {
          final m = metadataOnly > 0 ? ', $metadataOnly Metadaten aktualisiert' : '';
          return cancelled
              ? 'Synchronisierung gestoppt: $downloaded gespeichert$m, $failed fehlgeschlagen.'
              : 'Synchronisierung fertig: $downloaded gespeichert$m, $failed fehlgeschlagen.';
        }(),
      'sv' => () {
          final m = metadataOnly > 0 ? ', $metadataOnly metadata uppdaterad' : '';
          return cancelled
              ? 'Synk stoppad: $downloaded sparade$m, $failed misslyckades.'
              : 'Synk klar: $downloaded sparade$m, $failed misslyckades.';
        }(),
      'fr' => () {
          final m = metadataOnly > 0 ? ', $metadataOnly métadonnées mises à jour' : '';
          return cancelled
              ? 'Synchro arrêtée : $downloaded enregistrés$m, $failed échecs.'
              : 'Synchro terminée : $downloaded enregistrés$m, $failed échecs.';
        }(),
      'es' => () {
          final m = metadataOnly > 0 ? ', $metadataOnly metadatos actualizados' : '';
          return cancelled
              ? 'Sincronización detenida: $downloaded guardados$m, $failed fallidos.'
              : 'Sincronización completa: $downloaded guardados$m, $failed fallidos.';
        }(),
      _ => () {
          final m = metadataOnly > 0 ? ', $metadataOnly metatietoa päivitetty' : '';
          return cancelled
              ? 'Synkronointi keskeytetty: $downloaded tallennettu$m, $failed epäonnistui.'
              : 'Synkronointi valmis: $downloaded tallennettu$m, $failed epäonnistui.';
        }(),
    };
  }

  String get storageSection => _t(
        fi: 'Kohdehakemisto',
        en: 'Destination Folder',
        de: 'Zielordner',
        sv: 'Målmapp',
        fr: 'Dossier de destination',
        es: 'Carpeta de destino',
      );

  String get storageModeDirect => _t(
        fi: 'Suora /Books-hakemisto',
        en: 'Direct /Books folder',
        de: 'Direkter /Books-Ordner',
        sv: 'Direkt /Books-mapp',
        fr: 'Dossier /Books direct',
        es: 'Carpeta /Books directa',
      );

  String get storageModeSaf => _t(
        fi: 'Android SAF -kansionvalitsin',
        en: 'Android SAF folder picker',
        de: 'Android-SAF-Ordnerauswahl',
        sv: 'Android SAF-mappväljare',
        fr: 'Sélecteur de dossier Android SAF',
        es: 'Selector de carpetas Android SAF',
      );

  String get booksFolderPathLabel => _t(
        fi: 'Kirjahakemiston polku',
        en: 'Books directory path',
        de: 'Pfad des Buchordners',
        sv: 'Sökväg till bokmapp',
        fr: 'Chemin du dossier des livres',
        es: 'Ruta de la carpeta de libros',
      );

  String get grantStoragePermission => _t(
        fi: 'Myönnä tallennusoikeus',
        en: 'Grant Storage Permission',
        de: 'Speicherberechtigung erteilen',
        sv: 'Ge lagringstillstånd',
        fr: 'Accorder la permission de stockage',
        es: 'Conceder permiso de almacenamiento',
      );

  String get permissionGranted => _t(
        fi: 'Tallennusoikeus myönnetty',
        en: 'Storage permission granted',
        de: 'Speicherberechtigung erteilt',
        sv: 'Lagringstillstånd beviljat',
        fr: 'Permission de stockage accordée',
        es: 'Permiso de almacenamiento concedido',
      );

  String get permissionMissing => _t(
        fi: 'Tallennusoikeus puuttuu',
        en: 'Storage permission required',
        de: 'Speicherberechtigung erforderlich',
        sv: 'Lagringstillstånd krävs',
        fr: 'Permission de stockage requise',
        es: 'Se requiere permiso de almacenamiento',
      );

  String get chooseSafFolder => _t(
        fi: 'Valitse kansio (SAF)...',
        en: 'Choose Folder (SAF)...',
        de: 'Ordner wählen (SAF)...',
        sv: 'Välj mapp (SAF)...',
        fr: 'Choisir un dossier (SAF)...',
        es: 'Elegir carpeta (SAF)...',
      );

  String get safFolderNotSelected => _t(
        fi: 'SAF-kansiota ei ole vielä valittu',
        en: 'No SAF folder selected yet',
        de: 'Noch kein SAF-Ordner ausgewählt',
        sv: 'Ingen SAF-mapp vald ännu',
        fr: 'Aucun dossier SAF sélectionné',
        es: 'Aún no se ha seleccionado carpeta SAF',
      );

  String get deviceSection => _t(
        fi: 'Laite ja kieli',
        en: 'Device & Language',
        de: 'Gerät & Sprache',
        sv: 'Enhet & språk',
        fr: 'Appareil et langue',
        es: 'Dispositivo e idioma',
      );

  String get deviceNameLabel => _t(
        fi: 'Laitteen nimi',
        en: 'Device Name',
        de: 'Gerätename',
        sv: 'Enhetsnamn',
        fr: 'Nom de l\'appareil',
        es: 'Nombre del dispositivo',
      );

  String get deviceModelLabel => _t(
        fi: 'Android-malli',
        en: 'Android Model',
        de: 'Android-Modell',
        sv: 'Android-modell',
        fr: 'Modèle Android',
        es: 'Modelo Android',
      );

  String get clientIdLabel => _t(
        fi: 'Laitteen Client ID',
        en: 'Device Client ID',
        de: 'Geräte-Client-ID',
        sv: 'Enhetens Client ID',
        fr: 'ID client de l\'appareil',
        es: 'ID de cliente del dispositivo',
      );

  String get languageLabel => _t(
        fi: 'Kieli',
        en: 'Language',
        de: 'Sprache',
        sv: 'Språk',
        fr: 'Langue',
        es: 'Idioma',
      );

  String get saveSettings => _t(
        fi: 'Tallenna asetukset',
        en: 'Save Settings',
        de: 'Einstellungen speichern',
        sv: 'Spara inställningar',
        fr: 'Enregistrer les paramètres',
        es: 'Guardar ajustes',
      );

  String get settingsSaved => _t(
        fi: 'Asetukset tallennettu',
        en: 'Settings saved',
        de: 'Einstellungen gespeichert',
        sv: 'Inställningar sparade',
        fr: 'Paramètres enregistrés',
        es: 'Ajustes guardados',
      );

  String get syncedBooksHeader => _t(
        fi: 'Tallennetut kirjat (metadata)',
        en: 'Saved Books (App Metadata)',
        de: 'Gespeicherte Bücher (App-Metadaten)',
        sv: 'Sparade böcker (metadata)',
        fr: 'Livres enregistrés (métadonnées)',
        es: 'Libros guardados (metadatos)',
      );

  String get noSyncedBooksYet => _t(
        fi: 'Ei vielä synkronoituja kirjoja.',
        en: 'No books synced yet.',
        de: 'Noch keine Bücher synchronisiert.',
        sv: 'Inga böcker synkroniserade ännu.',
        fr: 'Aucun livre synchronisé pour l\'instant.',
        es: 'Aún no hay libros sincronizados.',
      );

  String get activityLogHeader => _t(
        fi: 'Tapahtumaloki',
        en: 'Activity Log',
        de: 'Aktivitätsprotokoll',
        sv: 'Aktivitetslogg',
        fr: 'Journal d\'activité',
        es: 'Registro de actividad',
      );

  String get openLog => _t(
        fi: 'Avaa loki',
        en: 'Open Log',
        de: 'Protokoll öffnen',
        sv: 'Öppna logg',
        fr: 'Ouvrir le journal',
        es: 'Abrir registro',
      );

  String get copyAll => _t(
        fi: 'Kopioi kaikki',
        en: 'Copy All',
        de: 'Alles kopieren',
        sv: 'Kopiera allt',
        fr: 'Tout copier',
        es: 'Copiar todo',
      );

  String get close => _t(
        fi: 'Sulje',
        en: 'Close',
        de: 'Schließen',
        sv: 'Stäng',
        fr: 'Fermer',
        es: 'Cerrar',
      );

  String get logCopied => _t(
        fi: 'Loki kopioitu leikepöydälle',
        en: 'Log copied to clipboard',
        de: 'Protokoll in die Zwischenablage kopiert',
        sv: 'Loggen kopierad till urklipp',
        fr: 'Journal copié dans le presse-papiers',
        es: 'Registro copiado al portapapeles',
      );

  String get clearLog => _t(
        fi: 'Tyhjennä',
        en: 'Clear',
        de: 'Leeren',
        sv: 'Rensa',
        fr: 'Effacer',
        es: 'Limpiar',
      );

  String get helpTitle => _t(
        fi: 'Käyttöohje',
        en: 'User Guide',
        de: 'Benutzerhandbuch',
        sv: 'Användarguide',
        fr: 'Guide d\'utilisation',
        es: 'Guía de usuario',
      );

  List<(String, String)> get helpSections => switch (languageCode) {
        'en' => const [
            (
              '1. Purpose',
              'ReceiveCalibreBooks fetches new and updated e-books (.epub, .pdf, .mobi) from your ShareCalibreBooks JavaFX server over local Wi-Fi and saves them directly to your chosen Android folder (default: /Books). Use your favorite e-book reader app to read the books.',
            ),
            (
              '2. Quick Start',
              '1) Open Settings (gear icon) and set your JavaFX server IP address and port (for example 192.168.1.50 and 8080).\n'
                  '2) Choose storage mode: Direct /Books folder (grant permission) OR Android SAF folder picker.\n'
                  '3) On the home screen, enter the 6-digit One-Time PIN shown on the JavaFX server and tap "Fetch & Sync Books".',
            ),
            (
              '3. One-Time PIN Security',
              'Each sync session requires a fresh 6-digit PIN generated by the JavaFX server. The PIN is only sent in the HTTP request path and is never saved into the server URL. Once syncing finishes, the PIN expires automatically.',
            ),
            (
              '4. Storage (/Books & SAF) and Metadata',
              '• Direct /Books mode saves all formats (.epub, .pdf, .mobi) directly into /Books.\n'
                  '• Android SAF mode lets you pick any folder (including SD card) using Android\'s system folder picker.\n'
                  '• Every file is downloaded to a temporary .tmp file, verified with SHA-256, and moved atomically so interrupted downloads never corrupt your books.\n'
                  '• Internal sync state is stored in this app\'s private folder (synced_books_metadata.json), while a centralized calibre_metadata.json catalog is written to /Books (or your SAF folder) for external reader apps. Metadata-only changes in Calibre update calibre_metadata.json without re-downloading the book file.',
            ),
            (
              '5. No Background Service',
              'Syncing only runs when you open this app and start a sync. There is no background service draining battery.',
            ),
            (
              '6. Troubleshooting',
              '• Ensure phone and computer are on the same Wi-Fi network and port 8080 is allowed by the computer firewall.\n'
                  '• For USB testing with adb: run "adb reverse tcp:8080 tcp:8080" and use host 127.0.0.1.\n'
                  '• For Android emulator: use host 10.0.2.2.\n'
                  '• If multiple devices connected to the server in the same session, make sure this device is selected as [Active] on the JavaFX server. Only one device can sync at a time.',
            ),
            (
              '7. Deleted Books, Corrupted Files, and Transfer Errors',
              '• Deleted book from /Books or SAF: Before every sync, the app scans the real files in your destination folder. Any missing shared book is automatically re-downloaded (latest version) on the next sync. Uncheck "Share" on the JavaFX server if you do not want a deleted book back.\n'
                  '• Corrupted file during download: Prevented automatically via .tmp staging and SHA-256 verification. Corrupted .tmp files are discarded and the book is retried on the next sync.\n'
                  '• Corrupted file later on device storage: If a file is damaged on disk while its filename still exists in /Books, delete that file and sync again — or use "Share Selected Book to This Device" / "Force Update All for Device" on the JavaFX server.\n'
                  '• Transfer errors & network drops: Books are saved and acknowledged one by one, so already saved books are never lost. Simply enter the server\'s new 6-digit PIN and tap "Fetch & Sync Books" to transfer only the remaining/failed books.\n'
                  '• Stuck transfer & diagnostics: Tap "Stop Sync" here or click "New PIN" / "Stop Server" on the JavaFX server (the server also unlocks automatically after 3 minutes of inactivity). Tap "Open Log" to inspect or copy detailed error messages.',
            ),
          ],
        'de' => const [
            (
              '1. Zweck',
              'ReceiveCalibreBooks lädt neue und aktualisierte E-Books (.epub, .pdf, .mobi) über lokales WLAN von Ihrem ShareCalibreBooks-JavaFX-Server herunter und speichert sie in Ihrem gewählten Android-Ordner (Standard: /Books). Lesen Sie die Bücher mit Ihrer bevorzugten Lese-App.',
            ),
            (
              '2. Schnellstart',
              '1) Öffnen Sie die Einstellungen (Zahnradsymbol) und geben Sie Server-IP und Port ein (z. B. 192.168.1.50 und 8080).\n'
                  '2) Wählen Sie den Speichermodus: Direkter /Books-Ordner (Berechtigung erteilen) ODER Android-SAF-Ordnerauswahl.\n'
                  '3) Geben Sie auf dem Startbildschirm die 6-stellige Einmal-PIN vom JavaFX-Server ein und tippen Sie auf "Bücher abrufen & synchronisieren".',
            ),
            (
              '3. Einmal-PIN-Sicherheit',
              'Jede Synchronisierung erfordert eine neue, vom JavaFX-Server generierte 6-stellige PIN. Die PIN wird nur im HTTP-Pfad gesendet und niemals in der Server-URL gespeichert. Nach Abschluss verfällt die PIN automatisch.',
            ),
            (
              '4. Speicher (/Books & SAF) und Metadaten',
              '• Der direkte /Books-Modus speichert alle Formate (.epub, .pdf, .mobi) direkt in /Books.\n'
                  '• Im Android-SAF-Modus können Sie jeden beliebigen Ordner (auch SD-Karte) über den System-Dialog wählen.\n'
                  '• Jede Datei wird zuerst in eine .tmp-Datei geladen, per SHA-256 geprüft und atomar verschoben.\n'
                  '• Der interne Sync-Status liegt im privaten App-Ordner (synced_books_metadata.json), während ein zentraler calibre_metadata.json-Katalog für externe Lese-Apps in /Books (oder SAF) geschrieben wird. Reine Metadatenänderungen aktualisieren calibre_metadata.json ohne erneuten Buchdownload.',
            ),
            (
              '5. Kein Hintergrunddienst',
              'Die Synchronisierung läuft nur, wenn Sie die App öffnen und sie manuell starten. Es gibt keinen akkubelastenden Hintergrunddienst.',
            ),
            (
              '6. Fehlerbehebung',
              '• Stellen Sie sicher, dass Smartphone und PC im selben WLAN sind und Port 8080 in der Firewall freigegeben ist.\n'
                  '• Für USB-Tests mit adb: "adb reverse tcp:8080 tcp:8080" ausführen und Host 127.0.0.1 verwenden.\n'
                  '• Für den Android-Emulator: Host 10.0.2.2 verwenden.\n'
                  '• Falls mehrere Geräte verbunden sind, muss dieses Gerät auf dem JavaFX-Server als [Aktiv] gewählt sein. Es kann immer nur ein Gerät gleichzeitig synchronisieren.',
            ),
            (
              '7. Gelöschte Bücher, beschädigte Dateien & Fehler',
              '• Gelöschtes Buch: Vor jeder Synchronisierung prüft die App die echten Dateien im Zielordner. Fehlende freigegebene Bücher werden automatisch neu geladen. Deaktivieren Sie "Freigeben" auf dem Server, wenn das Buch nicht zurückkehren soll.\n'
                  '• Beschädigung beim Download: Wird durch .tmp-Zwischenspeicherung und SHA-256-Prüfung verhindert.\n'
                  '• Später beschädigte Datei: Datei aus /Books löschen und erneut synchronisieren — oder auf dem Server "Ausgewähltes Buch für dieses Gerät freigeben" / "Alle für Gerät aktualisieren" nutzen.\n'
                  '• Abbrüche & Diagnose: Bücher werden einzeln bestätigt; bereits geladene bleiben erhalten. Mit "Abbrechen" stoppen Sie den Vorgang, über "Protokoll öffnen" sehen Sie alle Fehlerdetails.',
            ),
          ],
        'sv' => const [
            (
              '1. Syfte',
              'ReceiveCalibreBooks hämtar nya och uppdaterade e-böcker (.epub, .pdf, .mobi) från din ShareCalibreBooks JavaFX-server via lokalt Wi-Fi och sparar dem i vald Android-mapp (standard: /Books). Använd valfri läsapp för att läsa böckerna.',
            ),
            (
              '2. Snabbstart',
              '1) Öppna Inställningar (kugghjulet) och ange serverns IP-adress och port (t.ex. 192.168.1.50 och 8080).\n'
                  '2) Välj lagringsläge: Direkt /Books-mapp (ge tillstånd) ELLER Android SAF-mappväljare.\n'
                  '3) På startskärmen anger du den 6-siffriga engångs-PIN-koden från JavaFX-servern och trycker på "Hämta och synka böcker".',
            ),
            (
              '3. Engångs-PIN-säkerhet',
              'Varje synksession kräver en ny 6-siffrig PIN-kod genererad av JavaFX-servern. PIN-koden skickas bara i HTTP-sökvägen och sparas aldrig i serveradressen. När synkningen är klar förbrukas den automatiskt.',
            ),
            (
              '4. Lagring (/Books & SAF) och metadata',
              '• Direkt /Books-läge sparar alla format (.epub, .pdf, .mobi) direkt i /Books.\n'
                  '• Android SAF-läge låter dig välja valfri mapp (inklusive SD-kort) med systemets mappväljare.\n'
                  '• Varje fil laddas ner till en temporär .tmp-fil, verifieras med SHA-256 och flyttas atomärt.\n'
                  '• Intern synkstatus sparas i appens privata mapp (synced_books_metadata.json), medan en central calibre_metadata.json skrivs till /Books (eller SAF) för externa läsappar. Enbart metadataändringar i Calibre uppdaterar calibre_metadata.json utan att ladda ner bokfilen igen.',
            ),
            (
              '5. Ingen bakgrundstjänst',
              'Synkronisering körs endast när du öppnar appen och startar en synk. Det finns ingen bakgrundstjänst som drar batteri.',
            ),
            (
              '6. Felsökning',
              '• Kontrollera att telefon och dator är på samma Wi-Fi-nätverk och att brandväggen tillåter port 8080.\n'
                  '• För USB-test med adb: kör "adb reverse tcp:8080 tcp:8080" och använd värd 127.0.0.1.\n'
                  '• För Android-emulator: använd värd 10.0.2.2.\n'
                  '• Om flera enheter anslutit till servern, se till att denna enhet är vald som [Aktiv] på JavaFX-servern. Endast en enhet kan synka åt gången.',
            ),
            (
              '7. Borttagna böcker, skadade filer och fel',
              '• Borttagen bok: Före varje synk skannar appen de faktiska filerna i målmappen. Saknade delade böcker laddas ner automatiskt igen. Avmarkera "Dela" på servern om du inte vill ha tillbaka boken.\n'
                  '• Skadad fil vid nedladdning: Förhindras automatiskt med .tmp-fil och SHA-256-kontroll.\n'
                  '• Skadad fil på lagring: Ta bort filen från /Books och synka igen — eller använd "Dela vald bok till denna enhet" / "Tvinga uppdatering av alla för enhet" på servern.\n'
                  '• Nätverksavbrott & logg: Böcker sparas och bekräftas en i taget. Tryck "Avbryt" för att stoppa eller "Öppna logg" för att se detaljerade felmeddelanden.',
            ),
          ],
        'fr' => const [
            (
              '1. Objectif',
              'ReceiveCalibreBooks récupère les livres numériques (.epub, .pdf, .mobi) depuis votre serveur JavaFX ShareCalibreBooks sur le Wi-Fi local et les enregistre dans votre dossier Android choisi (par défaut : /Books). Utilisez votre lecteur habituel pour lire.',
            ),
            (
              '2. Démarrage rapide',
              '1) Ouvrez les Paramètres (engrenage) et saisissez l\'IP et le port du serveur JavaFX (ex. 192.168.1.50 et 8080).\n'
                  '2) Choisissez le mode de stockage : dossier /Books direct (accorder la permission) OU sélecteur Android SAF.\n'
                  '3) Sur l\'accueil, saisissez le code PIN unique à 6 chiffres affiché sur le serveur et appuyez sur "Récupérer et synchroniser".',
            ),
            (
              '3. Sécurité par PIN unique',
              'Chaque session de synchronisation exige un nouveau code PIN à 6 chiffres généré par le serveur JavaFX. Le PIN n\'est envoyé que dans le chemin HTTP et n\'est jamais enregistré dans l\'URL du serveur.',
            ),
            (
              '4. Stockage (/Books & SAF) et métadonnées',
              '• Le mode /Books direct enregistre tous les formats (.epub, .pdf, .mobi) dans /Books.\n'
                  '• Le mode Android SAF permet de choisir n\'importe quel dossier (y compris carte SD).\n'
                  '• Chaque fichier est téléchargé vers un fichier .tmp, vérifié par SHA-256 puis déplacé de façon atomique.\n'
                  '• L\'état interne est stocké dans le dossier privé de l\'app (synced_books_metadata.json), tandis qu\'un catalogue centralisé calibre_metadata.json est écrit dans /Books (ou SAF) pour les applications de lecture externes. Les changements de métadonnées seules mettent à jour calibre_metadata.json sans retélécharger le livre.',
            ),
            (
              '5. Aucun service en arrière-plan',
              'La synchronisation ne s\'exécute que lorsque vous ouvrez l\'application et lancez une synchro. Aucun service en arrière-plan ne consomme la batterie.',
            ),
            (
              '6. Dépannage',
              '• Vérifiez que le téléphone et l\'ordinateur sont sur le même Wi-Fi et que le port 8080 est autorisé par le pare-feu.\n'
                  '• Test USB avec adb : exécutez "adb reverse tcp:8080 tcp:8080" et utilisez l\'hôte 127.0.0.1.\n'
                  '• Émulateur Android : utilisez l\'hôte 10.0.2.2.\n'
                  '• Si plusieurs appareils sont connectés, vérifiez que cet appareil est [Actif] sur le serveur JavaFX. Un seul appareil peut synchroniser à la fois.',
            ),
            (
              '7. Livres supprimés, fichiers corrompus et erreurs',
              '• Livre supprimé : avant chaque synchro, l\'app scanne les fichiers réels du dossier cible. Tout livre manquant est retéléchargé automatiquement. Décochez "Partager" sur le serveur pour éviter son retour.\n'
                  '• Corruption au téléchargement : évitée via .tmp et vérification SHA-256.\n'
                  '• Fichier endommagé sur l\'appareil : supprimez-le de /Books et resynchronisez, ou utilisez "Partager le livre sélectionné" / "Forcer la mise à jour" sur le serveur.\n'
                  '• Coupures et journaux : les livres sont confirmés un par un. Appuyez sur "Arrêter" pour interrompre ou "Ouvrir le journal" pour consulter les erreurs.',
            ),
          ],
        'es' => const [
            (
              '1. Propósito',
              'ReceiveCalibreBooks descarga libros electrónicos nuevos y actualizados (.epub, .pdf, .mobi) desde tu servidor JavaFX ShareCalibreBooks por Wi-Fi local y los guarda en la carpeta Android elegida (por defecto: /Books). Usa tu lector favorito para leerlos.',
            ),
            (
              '2. Inicio rápido',
              '1) Abre Ajustes (engranaje) e introduce la IP y el puerto del servidor JavaFX (p. ej., 192.168.1.50 y 8080).\n'
                  '2) Elige el modo de almacenamiento: carpeta /Books directa (conceder permiso) O selector Android SAF.\n'
                  '3) En la pantalla principal, introduce el PIN de 6 dígitos del servidor JavaFX y pulsa "Obtener y sincronizar libros".',
            ),
            (
              '3. Seguridad con PIN de un solo uso',
              'Cada sesión de sincronización requiere un PIN de 6 dígitos nuevo generado por el servidor JavaFX. El PIN solo se envía en la ruta HTTP y nunca se guarda en la URL del servidor.',
            ),
            (
              '4. Almacenamiento (/Books & SAF) y metadatos',
              '• El modo /Books directo guarda todos los formatos (.epub, .pdf, .mobi) en /Books.\n'
                  '• El modo Android SAF permite elegir cualquier carpeta (incluida tarjeta SD).\n'
                  '• Cada archivo se descarga a un .tmp temporal, se verifica con SHA-256 y se mueve de forma atómica.\n'
                  '• El estado interno se guarda en la carpeta privada de la app (synced_books_metadata.json), mientras que en /Books (o SAF) se escribe el catálogo centralizado calibre_metadata.json para lectores externos. Los cambios solo de metadatos en Calibre actualizan calibre_metadata.json sin volver a descargar el libro.',
            ),
            (
              '5. Sin servicio en segundo plano',
              'La sincronización solo se ejecuta cuando abres la app y la inicias manualmente. No hay ningún servicio en segundo plano consumiendo batería.',
            ),
            (
              '6. Solución de problemas',
              '• Asegúrate de que el móvil y el ordenador estén en el mismo Wi-Fi y el puerto 8080 esté permitido en el cortafuegos.\n'
                  '• Pruebas USB con adb: ejecuta "adb reverse tcp:8080 tcp:8080" y usa el host 127.0.0.1.\n'
                  '• Emulador Android: usa el host 10.0.2.2.\n'
                  '• Si hay varios dispositivos conectados, verifica que este esté marcado como [Activo] en el servidor JavaFX. Solo un dispositivo puede sincronizar a la vez.',
            ),
            (
              '7. Libros eliminados, archivos dañados y errores',
              '• Libro eliminado: antes de cada sincronización, la app escanea los archivos reales de la carpeta destino y vuelve a descargar los faltantes. Desmarca "Compartir" en el servidor si no quieres recuperarlo.\n'
                  '• Corrupción al descargar: evitada automáticamente mediante .tmp y verificación SHA-256.\n'
                  '• Archivo dañado en almacenamiento: bórralo de /Books y sincroniza de nuevo, o usa "Compartir libro seleccionado" / "Forzar actualización" en el servidor.\n'
                  '• Cortes y registro: los libros se confirman uno a uno. Pulsa "Detener" para cancelar o "Abrir registro" para ver errores detallados.',
            ),
          ],
        _ => const [
            (
              '1. Tarkoitus',
              'ReceiveCalibreBooks hakee uudet ja päivittyneet kirjat (.epub, .pdf, .mobi) paikallisessa Wi-Fi-verkossa toimivalta ShareCalibreBooks JavaFX -palvelimelta ja tallentaa ne valitsemaasi Android-hakemistoon (oletus: /Books). Varsinainen lukeminen tapahtuu erillisellä lukuohjelmalla.',
            ),
            (
              '2. Pikakäynnistys',
              '1) Avaa Asetukset (rataskuvake) ja syötä JavaFX-palvelimen IP-osoite sekä portti (esim. 192.168.1.50 ja 8080).\n'
                  '2) Valitse tallennustapa: Suora /Books-hakemisto (myönnä tallennusoikeus) TAI Android SAF -kansionvalitsin.\n'
                  '3) Syötä päänäkymässä JavaFX-palvelimen näyttämä 6-numeroinen kertakäyttöinen PIN-koodi ja paina "Hae ja synkronoi kirjat".',
            ),
            (
              '3. Kertakäyttöinen PIN-koodi',
              'Jokainen synkronointikerta vaatii uuden, palvelimen generoiman 6-numeroisen PIN-koodin. PIN välitetään vain HTTP-polussa eikä sitä tallenneta palvelimen osoiteasetukseen. Synkronoinnin päätyttyä PIN vanhenee automaattisesti.',
            ),
            (
              '4. Tallennus (/Books & SAF) ja metadata',
              '• Suora /Books-tila tallentaa kaikki formaatit (.epub, .pdf, .mobi) samaan /Books-hakemistoon.\n'
                  '• Android SAF -tila mahdollistaa minkä tahansa kansion (myös muistikortin) valinnan Androidin järjestelmävalitsimella.\n'
                  '• Jokainen tiedosto ladataan ensin .tmp-tiedostoon, varmistetaan SHA-256-tarkistussummalla ja siirretään vasta valmiina kohdekansioon.\n'
                  '• Sisäinen synkronointitila tallennetaan sovelluksen omaan hakemistoon (synced_books_metadata.json), ja kohdekansioon (/Books tai SAF) kirjoitetaan keskitetty calibre_metadata.json-metadatatiedosto erillistä lukuohjelmaa varten. Pelkät metadatamuutokset Calibressa päivittävät tämän tiedoston lataamatta kirjaa uudelleen.',
            ),
            (
              '5. Ei taustapalvelua',
              'Kirjojen haku käynnistyy vain, kun avaat sovelluksen ja käynnistät synkronoinnin. Erillistä akkua kuluttavaa taustapalvelua ei ole.',
            ),
            (
              '6. Vianmääritys',
              '• Varmista, että puhelin ja tietokone ovat samassa Wi-Fi-verkossa ja palomuuri sallii palvelimen portin.\n'
                  '• USB-testauksessa: aja koneella "adb reverse tcp:8080 tcp:8080" ja käytä osoitetta 127.0.0.1.\n'
                  '• Android-emulaattorissa käytä osoitetta 10.0.2.2.\n'
                  '• Jos palvelimeen on yhdistänyt useampi laite samassa istunnossa, varmista että tämä laite on valittu aktiiviseksi ([Aktiivinen]) JavaFX-palvelimessa. Vain yksi laite voi synkronoida kerrallaan.',
            ),
            (
              '7. Poistetut kirjat, vioittuneet tiedostot ja siirtovirheet',
              '• Poistettu kirja /Books- tai SAF-kansiosta: Sovellus tarkistaa ennen jokaista synkronointia kohdekansion todelliset tiedostot. Puuttuva jaossa oleva kirja ladataan automaattisesti uudelleen (tuorein versio) seuraavassa synkronoinnissa. Jos et halua kirjaa takaisin, poista sen "Jaa"-valinta JavaFX-palvelimella.\n'
                  '• Latauksen aikana vioittunut tiedosto: Estetään automaattisesti .tmp-väliaikaistiedostolla ja SHA-256-tarkistuksella. Viallinen tiedosto hylätään ja kirja haetaan uudelleen seuraavassa synkronoinnissa.\n'
                  '• Myöhemmin levyllä vioittunut tiedosto: Jos kirjatiedosto on vaurioitunut mutta sen nimi on yhä /Books-kansiossa, poista tiedosto ja synkronoi uudelleen — tai käytä JavaFX-palvelimella "Jaa valittu kirja tälle laitteelle" / "Pakota kaikkien päivitys laitteelle".\n'
                  '• Siirtovirheet ja verkkokatkot: Kirjat tallennetaan ja kuitataan yksitellen, joten jo onnistuneet kirjat pysyvät tallessa. Syötä palvelimen uusi 6-numeroinen PIN ja paina "Hae ja synkronoi kirjat" jatkaaksesi vain puuttuvista/epäonnistuneista kirjoista.\n'
                  '• Jumittunut siirto ja virheiden tarkastelu: Paina "Keskeytä" tai JavaFX-palvelimella "Uusi PIN" / "Pysäytä palvelin" (palvelin avaa lukituksen myös automaattisesti 3 min käyttämättömyyden jälkeen). "Avaa loki" -napilla näet ja voit kopioida tarkat virheilmoitukset.',
            ),
          ],
      };

  String progressText(
    int current,
    int total,
    String fileName, {
    int alreadyDelivered = 0,
    int totalShared = 0,
    int downloaded = 0,
    int failed = 0,
  }) {
    final hasOverall = alreadyDelivered > 0 && totalShared > 0;
    return switch (languageCode) {
      'en' => () {
          final overall = hasOverall ? ' (overall ${alreadyDelivered + current} / $totalShared)' : '';
          return 'Downloading $current / $total$overall — saved: $downloaded, errors: $failed\n$fileName';
        }(),
      'de' => () {
          final overall = hasOverall ? ' (gesamt ${alreadyDelivered + current} / $totalShared)' : '';
          return 'Lade $current / $total$overall — gespeichert: $downloaded, Fehler: $failed\n$fileName';
        }(),
      'sv' => () {
          final overall = hasOverall ? ' (totalt ${alreadyDelivered + current} / $totalShared)' : '';
          return 'Hämtar $current / $total$overall — sparade: $downloaded, fel: $failed\n$fileName';
        }(),
      'fr' => () {
          final overall = hasOverall ? ' (total ${alreadyDelivered + current} / $totalShared)' : '';
          return 'Téléchargement $current / $total$overall — enregistrés : $downloaded, erreurs : $failed\n$fileName';
        }(),
      'es' => () {
          final overall = hasOverall ? ' (total ${alreadyDelivered + current} / $totalShared)' : '';
          return 'Descargando $current / $total$overall — guardados: $downloaded, errores: $failed\n$fileName';
        }(),
      _ => () {
          final overall = hasOverall ? ' (yht. ${alreadyDelivered + current} / $totalShared)' : '';
          return 'Ladataan $current / $total$overall — tallennettu: $downloaded, virheitä: $failed\n$fileName';
        }(),
    };
  }
}
