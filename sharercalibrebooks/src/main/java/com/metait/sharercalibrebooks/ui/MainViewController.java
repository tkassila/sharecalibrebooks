package com.metait.sharercalibrebooks.ui;

import com.metait.sharercalibrebooks.config.AppConfig;
import com.metait.sharercalibrebooks.config.AppConfigStore;
import com.metait.sharercalibrebooks.i18n.I18n;
import com.metait.sharercalibrebooks.model.BookEntry;
import com.metait.sharercalibrebooks.model.BookSyncState;
import com.metait.sharercalibrebooks.model.CalibreLibrary;
import com.metait.sharercalibrebooks.model.ClientDevice;
import com.metait.sharercalibrebooks.model.DeliveryRecord;
import com.metait.sharercalibrebooks.model.ShareStatusFilter;
import com.metait.sharercalibrebooks.server.BookHttpServer;
import com.metait.sharercalibrebooks.server.NetworkAddressResolver;
import com.metait.sharercalibrebooks.server.ServerEvent;
import com.metait.sharercalibrebooks.service.BookSyncStateResolver;
import com.metait.sharercalibrebooks.service.CatalogService;
import com.metait.sharercalibrebooks.service.PinSessionManager;
import com.metait.sharercalibrebooks.service.SyncDecisionService;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Single-view JavaFX controller for managing Calibre libraries, HTTP server status,
 * one-time PIN display, book sharing selection, visual sync status indicators,
 * general/per-device sharing filters, session-connected devices, and live sync logs.
 * All disk, SQLite, and HTTP operations run off the JavaFX Application Thread.
 */
public final class MainViewController {

    private static final long ALL_LIBRARIES_ID = -1L;
    private static final CalibreLibrary ALL_LIBRARIES_OPTION =
            new CalibreLibrary(ALL_LIBRARIES_ID, "__ALL__", Path.of(""), true);

    private static final DateTimeFormatter LOG_TIME_FMT =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    @FXML private Label serverStatusLabel;
    @FXML private Label portCaptionLabel;
    @FXML private TextField portField;
    @FXML private Button toggleServerButton;
    @FXML private Label addressCaptionLabel;
    @FXML private ComboBox<String> addressComboBox;
    @FXML private Button copyUrlButton;
    @FXML private Label pinCaptionLabel;
    @FXML private Label pinValueLabel;
    @FXML private Button newPinButton;
    @FXML private Label languageCaptionLabel;
    @FXML private ComboBox<String> languageComboBox;
    @FXML private Button helpButton;

    @FXML private Label librariesCaptionLabel;
    @FXML private ComboBox<CalibreLibrary> libraryComboBox;
    @FXML private Button addLibraryButton;
    @FXML private Button removeLibraryButton;
    @FXML private Button refreshButton;
    @FXML private Label deviceSummaryLabel;
    @FXML private Label bookCountLabel;

    @FXML private TextField searchField;
    @FXML private Label formatCaptionLabel;
    @FXML private ComboBox<String> formatFilterComboBox;
    @FXML private Label shareFilterCaptionLabel;
    @FXML private ComboBox<ShareStatusFilter> shareFilterComboBox;

    @FXML private TableView<BookTableRow> booksTable;
    @FXML private TableColumn<BookTableRow, Boolean> shareColumn;
    @FXML private TableColumn<BookTableRow, String> titleColumn;
    @FXML private TableColumn<BookTableRow, String> authorsColumn;
    @FXML private TableColumn<BookTableRow, String> formatColumn;
    @FXML private TableColumn<BookTableRow, String> libraryColumn;
    @FXML private TableColumn<BookTableRow, String> targetFileColumn;
    @FXML private TableColumn<BookTableRow, String> modifiedColumn;
    @FXML private TableColumn<BookTableRow, String> deliveredColumn;

    @FXML private Label devicesCaptionLabel;
    @FXML private ListView<ClientDevice> devicesListView;
    @FXML private Button forceAllButton;
    @FXML private Button shareBookToDeviceButton;
    @FXML private Button deviceHistoryButton;

    @FXML private HBox transferBar;
    @FXML private Label transferStatusLabel;
    @FXML private ProgressBar transferProgressBar;
    @FXML private Label transferCountersLabel;

    @FXML private Label logCaptionLabel;
    @FXML private Label statusInfoLabel;
    @FXML private Button openLogButton;
    @FXML private Button clearLogButton;
    @FXML private ScrollPane logScrollPane;
    @FXML private TextArea logArea;

    private Stage stage;
    private I18n i18n;
    private AppConfigStore configStore;
    private AppConfig appConfig;
    private CatalogService catalogService;
    private SyncDecisionService syncDecisionService;
    private PinSessionManager pinSessionManager;
    private BookHttpServer httpServer;
    private ExecutorService backgroundExecutor;

    private final ObservableList<BookTableRow> displayedRows = FXCollections.observableArrayList();
    private final ObservableList<ClientDevice> deviceItems = FXCollections.observableArrayList();
    private final ObservableList<CalibreLibrary> libraryItems = FXCollections.observableArrayList();
    private volatile List<BookEntry> allBooks = List.of();
    private volatile Map<String, BookEntry> allBooksByUid = Map.of();
    private volatile Map<String, DeliveryRecord> selectedDeviceDeliveries = Map.of();
    private volatile Set<String> selectedDeviceQueuedBooks = Set.of();
    private volatile Map<String, Integer> deliveredDeviceCounts = Map.of();
    private volatile Map<String, Integer> clientDeliveryCounts = Map.of();

    private String activeTransferClientId;
    private String activeTransferDeviceLabel;
    private String activeTransferBookUid;
    private int transferTotalCount = 0;
    private int transferAckedCount = 0;
    private int transferFailedCount = 0;
    private boolean transferInProgress = false;

    private DeviceHistoryDialog deviceHistoryDialog;
    private LogViewerDialog logViewerDialog;
    private final AtomicLong refreshGeneration = new AtomicLong();
    private boolean updatingLanguageCombo = false;
    private boolean updatingLibraryCombo = false;
    private boolean updatingDeviceList = false;
    private Alert activeScanDialog;

    public void initServices(
            Stage stage,
            I18n i18n,
            AppConfigStore configStore,
            AppConfig appConfig,
            CatalogService catalogService,
            SyncDecisionService syncDecisionService,
            PinSessionManager pinSessionManager,
            BookHttpServer httpServer,
            ExecutorService backgroundExecutor
    ) {
        this.stage = stage;
        this.i18n = i18n;
        this.configStore = configStore;
        this.appConfig = appConfig;
        this.catalogService = catalogService;
        this.syncDecisionService = syncDecisionService;
        this.pinSessionManager = pinSessionManager;
        this.httpServer = httpServer;
        this.backgroundExecutor = backgroundExecutor;

        setupControls();
        applyTranslations();
        updatePinDisplay(pinSessionManager.getCurrentPin());
        updateAddressOptions(appConfig.port());

        pinSessionManager.addPinChangeListener(newPin -> Platform.runLater(() -> updatePinDisplay(newPin)));
        httpServer.addEventListener(this::onServerEvent);
    }

    /**
     * Triggered via Platform.runLater right after the main window is shown at normal size,
     * so any initial library-scanning dialog appears cleanly over the visible main window.
     */
    public void startUpAfterShow() {
        loadInitialDataAsync();
        if (appConfig.autoStartServer()) {
            startServerAsync(appConfig.port());
        }
    }

    private void setupControls() {
        portField.setText(Integer.toString(appConfig.port()));

        // Language selector (FI default / EN / DE / SV / FR / ES)
        languageComboBox.setItems(FXCollections.observableArrayList(
                I18n.SUPPORTED_LANGUAGES.stream()
                        .map(I18n.LanguageOption::displayName)
                        .toList()
        ));
        updatingLanguageCombo = true;
        int selectedLangIdx = 0;
        for (int i = 0; i < I18n.SUPPORTED_LANGUAGES.size(); i++) {
            if (I18n.SUPPORTED_LANGUAGES.get(i).code().equals(i18n.getLanguageCode())) {
                selectedLangIdx = i;
                break;
            }
        }
        languageComboBox.getSelectionModel().select(selectedLangIdx);
        updatingLanguageCombo = false;
        languageComboBox.setOnAction(e -> {
            if (updatingLanguageCombo) {
                return;
            }
            int idx = languageComboBox.getSelectionModel().getSelectedIndex();
            String lang = (idx >= 0 && idx < I18n.SUPPORTED_LANGUAGES.size())
                    ? I18n.SUPPORTED_LANGUAGES.get(idx).code()
                    : "fi";
            i18n.setLanguage(lang);
            appConfig = appConfig.withLanguage(lang);
            saveConfigAsync(appConfig);
            applyTranslations();
            updateDeliveryColumnInPlace();
            devicesListView.refresh();
            if (deviceHistoryDialog != null && !deviceHistoryDialog.isShowing()) {
                deviceHistoryDialog = null;
            }
            if (logViewerDialog != null && !logViewerDialog.isShowing()) {
                logViewerDialog.dispose();
                logViewerDialog = null;
            }
        });

        // Libraries combo with "All libraries" sentinel option
        libraryComboBox.setItems(libraryItems);
        libraryComboBox.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(CalibreLibrary item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else if (item.id() == ALL_LIBRARIES_ID) {
                    setText(i18n.get("filter.allLibraries"));
                } else {
                    setText(item.name() + " (" + item.rootPath() + ")");
                }
            }
        });
        libraryComboBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(CalibreLibrary item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText("");
                } else if (item.id() == ALL_LIBRARIES_ID) {
                    setText(i18n.get("filter.allLibraries"));
                } else {
                    setText(item.name());
                }
            }
        });
        libraryComboBox.setOnAction(e -> {
            if (updatingLibraryCombo || libraryComboBox.getSelectionModel().getSelectedItem() == null) {
                return;
            }
            updateRemoveLibraryButtonState();
            scanCatalogAsync(true);
        });

        // Format filter
        formatFilterComboBox.setItems(FXCollections.observableArrayList("ALL", "EPUB", "PDF", "MOBI"));
        formatFilterComboBox.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText("ALL".equals(item) ? i18n.get("filter.allFormats") : item);
                }
            }
        });
        formatFilterComboBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText("");
                } else {
                    setText("ALL".equals(item) ? i18n.get("filter.allFormats") : item);
                }
            }
        });
        formatFilterComboBox.getSelectionModel().selectFirst();
        formatFilterComboBox.setOnAction(e -> rebuildBookRowsPreservingSelection());

        // General + per-device Share Status filter
        shareFilterComboBox.setItems(FXCollections.observableArrayList(ShareStatusFilter.values()));
        shareFilterComboBox.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(ShareStatusFilter item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : i18n.get(item.i18nKey()));
            }
        });
        shareFilterComboBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(ShareStatusFilter item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : i18n.get(item.i18nKey()));
            }
        });
        shareFilterComboBox.getSelectionModel().select(ShareStatusFilter.ALL);
        shareFilterComboBox.setOnAction(e -> rebuildBookRowsPreservingSelection());

        searchField.textProperty().addListener((obs, oldVal, newVal) -> rebuildBookRowsPreservingSelection());

        // Books TableView with live state-based row and cell styling
        booksTable.setItems(displayedRows);
        BookSyncUiSupport.installStateRowFactory(booksTable);

        shareColumn.setCellValueFactory(cell -> cell.getValue().sharedProperty());
        shareColumn.setCellFactory(col -> new CheckBoxTableCell<>(index -> {
            BookTableRow row = booksTable.getItems().get(index);
            return row.sharedProperty();
        }));
        titleColumn.setCellValueFactory(cell -> cell.getValue().titleProperty());
        authorsColumn.setCellValueFactory(cell -> cell.getValue().authorsProperty());
        formatColumn.setCellValueFactory(cell -> cell.getValue().formatProperty());
        libraryColumn.setCellValueFactory(cell -> cell.getValue().libraryProperty());
        targetFileColumn.setCellValueFactory(cell -> cell.getValue().targetFileNameProperty());
        modifiedColumn.setCellValueFactory(cell -> cell.getValue().modifiedAtProperty());
        deliveredColumn.setCellValueFactory(cell -> cell.getValue().deliveryStatusProperty());
        BookSyncUiSupport.installDeliveryStatusCellFactory(deliveredColumn);

        // Session-connected devices ListView: selecting a device sets it as the single active sync target
        devicesListView.setItems(deviceItems);
        devicesListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(ClientDevice device, boolean empty) {
                super.updateItem(device, empty);
                if (empty || device == null) {
                    setText(null);
                    return;
                }
                String activeId = syncDecisionService.getActiveClientId();
                boolean isActive = device.clientId().equals(activeId);
                long totalShared = allBooks.stream().filter(BookEntry::sharedEnabled).count();
                int deliveredCount = clientDeliveryCounts.getOrDefault(device.clientId(), 0);
                StringBuilder sb = new StringBuilder();
                sb.append(device.deviceName());
                if (isActive) {
                    sb.append(" ").append(i18n.get("device.activeBadge"));
                }
                if (device.forceFullSync()) {
                    sb.append(" ").append(i18n.get("device.forcePending"));
                }
                if (device.deviceModel() != null && !device.deviceModel().isBlank()) {
                    sb.append("\n").append(i18n.get("device.model", device.deviceModel()));
                }
                sb.append("\nID: ").append(device.clientId());
                sb.append("\n").append(i18n.get("device.deliveredCount", deliveredCount, totalShared));
                sb.append("\n").append(i18n.get("device.lastSeen", BookSyncUiSupport.TIME_FMT.format(device.lastSeenAt())));
                setText(sb.toString());
            }
        });
        devicesListView.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2) {
                ClientDevice clicked = devicesListView.getSelectionModel().getSelectedItem();
                if (clicked != null) {
                    openDeviceHistoryDialog(clicked.clientId());
                }
            }
        });
        devicesListView.getSelectionModel().selectedItemProperty().addListener((obs, oldDev, newDev) -> {
            if (updatingDeviceList) {
                return;
            }
            if (newDev != null) {
                syncDecisionService.setActiveClientId(newDev.clientId());
                devicesListView.refresh();
            }
            // Keep book checkboxes & selected row intact when switching devices
            refreshDeliveriesForSelectedDeviceAsync(newDev);
            refreshDeviceHistoryIfOpen();
        });

        // Keep vertical scrollbar visible on the bottom activity log without double scrollbars
        logArea.skinProperty().addListener((obs, oldSkin, newSkin) -> configureLogAreaScrollbar());
        Platform.runLater(this::configureLogAreaScrollbar);
    }

    private void configureLogAreaScrollbar() {
        Node inner = logArea.lookup(".scroll-pane");
        if (inner instanceof ScrollPane innerScroll) {
            innerScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.ALWAYS);
            innerScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        }
    }

    private void applyTranslations() {
        if (stage != null) {
            stage.setTitle(i18n.get("app.title"));
        }
        portCaptionLabel.setText(i18n.get("label.port"));
        addressCaptionLabel.setText(i18n.get("label.address"));
        copyUrlButton.setText(i18n.get("button.copyUrl"));
        pinCaptionLabel.setText(i18n.get("label.pin"));
        newPinButton.setText(i18n.get("button.newPin"));
        languageCaptionLabel.setText(i18n.get("label.language"));
        helpButton.setText(i18n.get("button.help"));

        librariesCaptionLabel.setText(i18n.get("label.libraries"));
        addLibraryButton.setText(i18n.get("button.addLibrary"));
        removeLibraryButton.setText(i18n.get("button.removeLibrary"));
        refreshButton.setText(i18n.get("button.refresh"));
        searchField.setPromptText(i18n.get("label.search"));
        formatCaptionLabel.setText(i18n.get("label.format"));
        shareFilterCaptionLabel.setText(i18n.get("label.shareFilter"));

        shareColumn.setText(i18n.get("col.share"));
        titleColumn.setText(i18n.get("col.title"));
        authorsColumn.setText(i18n.get("col.authors"));
        formatColumn.setText(i18n.get("col.format"));
        libraryColumn.setText(i18n.get("col.library"));
        targetFileColumn.setText(i18n.get("col.targetFile"));
        modifiedColumn.setText(i18n.get("col.modified"));
        deliveredColumn.setText(i18n.get("col.delivered"));

        devicesCaptionLabel.setText(i18n.get("label.devices"));
        devicesListView.setPlaceholder(new Label(i18n.get("device.none")));
        forceAllButton.setText(i18n.get("button.forceAll"));
        shareBookToDeviceButton.setText(i18n.get("button.shareBookToDevice"));
        deviceHistoryButton.setText(i18n.get("button.deviceHistory"));

        if (!transferInProgress) {
            resetTransferBarToIdle();
        }

        logCaptionLabel.setText(i18n.get("label.log"));
        openLogButton.setText(i18n.get("button.openLog"));
        clearLogButton.setText(i18n.get("button.clearLog"));

        refreshLocalizedComboBoxes();
        updateServerStatusUi();
        updateSummaryLabels();
    }

    private void refreshLocalizedComboBoxes() {
        // Trigger button-cell re-render for localized ComboBoxes
        String selectedFmt = formatFilterComboBox.getValue();
        formatFilterComboBox.setItems(FXCollections.observableArrayList("ALL", "EPUB", "PDF", "MOBI"));
        formatFilterComboBox.setValue(selectedFmt != null ? selectedFmt : "ALL");

        ShareStatusFilter selectedFilter = shareFilterComboBox.getValue();
        shareFilterComboBox.setItems(FXCollections.observableArrayList(ShareStatusFilter.values()));
        shareFilterComboBox.setValue(selectedFilter != null ? selectedFilter : ShareStatusFilter.ALL);

        CalibreLibrary selectedLib = libraryComboBox.getValue();
        updatingLibraryCombo = true;
        List<CalibreLibrary> copy = new ArrayList<>(libraryItems);
        libraryItems.setAll(copy);
        if (selectedLib != null) {
            libraryComboBox.getSelectionModel().select(selectedLib);
        }
        updatingLibraryCombo = false;
    }

    private void updateServerStatusUi() {
        boolean running = httpServer != null && httpServer.isRunning();
        serverStatusLabel.getStyleClass().removeAll("status-running", "status-stopped");
        toggleServerButton.getStyleClass().removeAll("primary-button", "danger-button");
        if (running) {
            serverStatusLabel.setText(i18n.get("status.running", httpServer.getPort()));
            serverStatusLabel.getStyleClass().add("status-running");
            toggleServerButton.setText(i18n.get("button.stopServer"));
            toggleServerButton.getStyleClass().add("danger-button");
            portField.setDisable(true);
            updateAddressOptions(httpServer.getPort());
        } else {
            serverStatusLabel.setText(i18n.get("status.stopped"));
            serverStatusLabel.getStyleClass().add("status-stopped");
            toggleServerButton.setText(i18n.get("button.startServer"));
            toggleServerButton.getStyleClass().add("primary-button");
            portField.setDisable(false);
        }
    }

    private void updateAddressOptions(int port) {
        List<String> urls = NetworkAddressResolver.findLocalIpv4Addresses().stream()
                .map(ip -> "http://" + ip + ":" + port)
                .toList();
        addressComboBox.setItems(FXCollections.observableArrayList(urls));
        if (!urls.isEmpty()) {
            addressComboBox.getSelectionModel().selectFirst();
        }
    }

    private void updatePinDisplay(String pin) {
        if (pin != null && pin.length() == 6) {
            pinValueLabel.setText(pin.substring(0, 3) + " " + pin.substring(3));
        } else {
            pinValueLabel.setText(pin != null ? pin : "------");
        }
    }

    /**
     * Opens a small non-blocking information dialog with an OK button while scanning books.
     * The user may close it manually with OK, or it closes automatically when scanning finishes.
     */
    private Alert showScanningDialog() {
        closeScanningDialog(activeScanDialog);
        Alert alert = new Alert(Alert.AlertType.INFORMATION, i18n.get("dialog.scanningBooks"), ButtonType.OK);
        alert.setTitle(i18n.get("app.title"));
        alert.setHeaderText(null);
        if (stage != null && stage.isShowing()) {
            alert.initOwner(stage);
        }
        alert.initModality(Modality.NONE);
        alert.setOnHidden(e -> {
            if (activeScanDialog == alert) {
                activeScanDialog = null;
            }
        });
        activeScanDialog = alert;
        alert.show();
        return alert;
    }

    private void closeScanningDialog(Alert dialog) {
        if (dialog != null && dialog.isShowing()) {
            dialog.close();
        }
        if (activeScanDialog == dialog) {
            activeScanDialog = null;
        }
    }

    private void populateLibrariesCombo(List<CalibreLibrary> libs, Long selectLibraryId) {
        updatingLibraryCombo = true;
        List<CalibreLibrary> items = new ArrayList<>();
        if (!libs.isEmpty()) {
            items.add(ALL_LIBRARIES_OPTION);
            items.addAll(libs);
        }
        libraryItems.setAll(items);
        if (!items.isEmpty()) {
            CalibreLibrary toSelect = items.get(0);
            if (selectLibraryId != null) {
                for (CalibreLibrary lib : items) {
                    if (lib.id() == selectLibraryId) {
                        toSelect = lib;
                        break;
                    }
                }
            }
            libraryComboBox.getSelectionModel().select(toSelect);
        }
        updatingLibraryCombo = false;
        updateRemoveLibraryButtonState();
    }

    private void updateRemoveLibraryButtonState() {
        CalibreLibrary selected = libraryComboBox.getSelectionModel().getSelectedItem();
        removeLibraryButton.setDisable(transferInProgress || selected == null || selected.id() == ALL_LIBRARIES_ID);
    }

    /**
     * Locks or unlocks all state-mutating GUI controls while a book transfer is active.
     * Emergency abort controls ("New PIN" and "Stop Server") and read-only search/filter/log controls
     * always remain enabled.
     */
    private void applyTransferUiLock(boolean locked) {
        libraryComboBox.setDisable(locked);
        addLibraryButton.setDisable(locked);
        refreshButton.setDisable(locked);
        updateRemoveLibraryButtonState();

        booksTable.setEditable(!locked);
        shareColumn.setEditable(!locked);
        devicesListView.setDisable(locked);
        forceAllButton.setDisable(locked);
        shareBookToDeviceButton.setDisable(locked);

        // Escape hatches ALWAYS stay enabled:
        newPinButton.setDisable(false);
        toggleServerButton.setDisable(false);

        if (locked) {
            setStatusInfo(i18n.get("status.transferLocked"));
        } else if (i18n.get("status.transferLocked").equals(statusInfoLabel.getText())) {
            setStatusInfo(i18n.get("status.ready"));
        }
        if (deviceHistoryDialog != null && deviceHistoryDialog.isShowing()) {
            deviceHistoryDialog.updateTransferLockState();
        }
    }

    private void loadInitialDataAsync() {
        List<CalibreLibrary> existingLibs = catalogService.listLibraries();
        Alert scanDialog = existingLibs.isEmpty() ? null : showScanningDialog();
        setStatusInfo(i18n.get("status.scanning"));

        backgroundExecutor.submit(() -> {
            List<CalibreLibrary> libs = catalogService.listLibraries();
            List<ClientDevice> sessionClients = syncDecisionService.listSessionClients();
            Map<String, Integer> deliveryCounts = syncDecisionService.countDeliveredClientsByBookUid();
            Map<String, Integer> perClientCounts = syncDecisionService.countDeliveriesByClientId();
            List<BookEntry> books = List.of();
            String errorMsg = null;
            try {
                books = catalogService.refreshCatalog();
            } catch (IOException e) {
                errorMsg = e.getMessage();
            }
            List<BookEntry> finalBooks = books;
            String finalError = errorMsg;
            Platform.runLater(() -> {
                closeScanningDialog(scanDialog);
                populateLibrariesCombo(libs, null);
                deliveredDeviceCounts = deliveryCounts;
                clientDeliveryCounts = perClientCounts;
                setCatalogSnapshot(finalBooks);
                refreshDeviceListUi(sessionClients);
                rebuildBookRowsPreservingSelection();
                if (finalError != null) {
                    appendLog("ERROR: " + finalError);
                    setStatusInfo(i18n.get("error.libraryLoad", finalError));
                } else {
                    setStatusInfo(i18n.get("status.ready"));
                }
            });
        });
    }

    private void scanCatalogAsync(boolean showDialog) {
        Alert scanDialog = showDialog ? showScanningDialog() : null;
        setStatusInfo(i18n.get("status.scanning"));
        long gen = refreshGeneration.incrementAndGet();
        ClientDevice currentDevice = devicesListView.getSelectionModel().getSelectedItem();
        String currentDeviceId = currentDevice != null ? currentDevice.clientId() : syncDecisionService.getActiveClientId();
        backgroundExecutor.submit(() -> {
            List<BookEntry> books = List.of();
            String errorMsg = null;
            try {
                books = catalogService.refreshCatalog();
            } catch (IOException e) {
                errorMsg = e.getMessage();
            }
            List<ClientDevice> sessionClients = syncDecisionService.listSessionClients();
            Map<String, Integer> deliveryCounts = syncDecisionService.countDeliveredClientsByBookUid();
            Map<String, Integer> perClientCounts = syncDecisionService.countDeliveriesByClientId();
            Map<String, DeliveryRecord> byBookUid = new HashMap<>();
            Set<String> queued = Set.of();
            if (currentDeviceId != null) {
                for (DeliveryRecord d : syncDecisionService.listDeliveriesForClient(currentDeviceId)) {
                    byBookUid.put(d.bookUid(), d);
                }
                queued = syncDecisionService.listQueuedBookUidsForClient(currentDeviceId);
            }
            List<BookEntry> finalBooks = books;
            Set<String> finalQueued = queued;
            String finalError = errorMsg;
            Platform.runLater(() -> {
                closeScanningDialog(scanDialog);
                if (gen != refreshGeneration.get()) {
                    return;
                }
                deliveredDeviceCounts = deliveryCounts;
                clientDeliveryCounts = perClientCounts;
                selectedDeviceDeliveries = byBookUid;
                selectedDeviceQueuedBooks = finalQueued;
                setCatalogSnapshot(finalBooks);
                refreshDeviceListUi(sessionClients);
                rebuildBookRowsPreservingSelection();
                refreshDeviceHistoryIfOpen();
                if (finalError != null) {
                    appendLog("ERROR: " + finalError);
                    setStatusInfo(i18n.get("error.libraryLoad", finalError));
                } else {
                    setStatusInfo(i18n.get("status.ready"));
                }
            });
        });
    }

    private void setCatalogSnapshot(List<BookEntry> books) {
        allBooks = books;
        Map<String, BookEntry> map = new HashMap<>(books.size());
        for (BookEntry entry : books) {
            map.put(entry.bookUid(), entry);
        }
        allBooksByUid = map;
    }

    private void refreshDeviceListUi(List<ClientDevice> sessionClients) {
        String activeId = syncDecisionService.getActiveClientId();
        ClientDevice previouslySelected = devicesListView.getSelectionModel().getSelectedItem();
        String desiredSelectionId = previouslySelected != null ? previouslySelected.clientId() : activeId;

        updatingDeviceList = true;
        try {
            deviceItems.setAll(sessionClients);
            if (desiredSelectionId != null) {
                for (ClientDevice dev : sessionClients) {
                    if (dev.clientId().equals(desiredSelectionId)) {
                        devicesListView.getSelectionModel().select(dev);
                        syncDecisionService.setActiveClientId(dev.clientId());
                        devicesListView.refresh();
                        return;
                    }
                }
            }
            if (!sessionClients.isEmpty()) {
                ClientDevice first = sessionClients.get(0);
                devicesListView.getSelectionModel().select(first);
                syncDecisionService.setActiveClientId(first.clientId());
            } else {
                devicesListView.getSelectionModel().clearSelection();
            }
            devicesListView.refresh();
        } finally {
            updatingDeviceList = false;
        }
    }

    private void refreshDeliveriesForSelectedDeviceAsync(ClientDevice device) {
        String targetClientId = device != null ? device.clientId() : null;
        long gen = refreshGeneration.incrementAndGet();
        backgroundExecutor.submit(() -> {
            List<BookEntry> latestCatalog = catalogService.getCatalog();
            Map<String, Integer> counts = syncDecisionService.countDeliveredClientsByBookUid();
            Map<String, Integer> perClientCounts = syncDecisionService.countDeliveriesByClientId();
            Map<String, DeliveryRecord> byBookUid = new HashMap<>();
            Set<String> queued = Set.of();
            if (targetClientId != null) {
                for (DeliveryRecord d : syncDecisionService.listDeliveriesForClient(targetClientId)) {
                    byBookUid.put(d.bookUid(), d);
                }
                queued = syncDecisionService.listQueuedBookUidsForClient(targetClientId);
            }
            Set<String> finalQueued = queued;
            Platform.runLater(() -> {
                if (gen != refreshGeneration.get()) {
                    return;
                }
                boolean catalogChanged = !latestCatalog.equals(allBooks);
                if (catalogChanged) {
                    setCatalogSnapshot(latestCatalog);
                }
                deliveredDeviceCounts = counts;
                clientDeliveryCounts = perClientCounts;
                selectedDeviceDeliveries = byBookUid;
                selectedDeviceQueuedBooks = finalQueued;
                devicesListView.refresh();

                applyRowsRefreshAfterStateChange(catalogChanged);
            });
        });
    }

    /**
     * Atomically reloads catalog, session devices, delivery counts, and active device deliveries
     * using a monotonic generation counter so stale virtual-thread reads never overwrite fresher state.
     */
    private void refreshLiveStateAsync(boolean refreshSessionClients) {
        long gen = refreshGeneration.incrementAndGet();
        ClientDevice currentSelected = devicesListView.getSelectionModel().getSelectedItem();
        String preferredClientId = currentSelected != null
                ? currentSelected.clientId()
                : syncDecisionService.getActiveClientId();

        backgroundExecutor.submit(() -> {
            List<BookEntry> latestCatalog = catalogService.getCatalog();
            List<ClientDevice> sessionClients = syncDecisionService.listSessionClients();
            Map<String, Integer> bookCounts = syncDecisionService.countDeliveredClientsByBookUid();
            Map<String, Integer> perClientCounts = syncDecisionService.countDeliveriesByClientId();

            String effectiveClientId = resolveEffectiveClientId(sessionClients, preferredClientId);
            Map<String, DeliveryRecord> byBookUid = new HashMap<>();
            Set<String> queued = Set.of();
            if (effectiveClientId != null) {
                for (DeliveryRecord d : syncDecisionService.listDeliveriesForClient(effectiveClientId)) {
                    byBookUid.put(d.bookUid(), d);
                }
                queued = syncDecisionService.listQueuedBookUidsForClient(effectiveClientId);
            }
            Set<String> finalQueued = queued;
            Platform.runLater(() -> {
                if (gen != refreshGeneration.get()) {
                    return;
                }
                boolean catalogChanged = !latestCatalog.equals(allBooks);
                if (catalogChanged) {
                    setCatalogSnapshot(latestCatalog);
                }
                deliveredDeviceCounts = bookCounts;
                clientDeliveryCounts = perClientCounts;
                selectedDeviceDeliveries = byBookUid;
                selectedDeviceQueuedBooks = finalQueued;
                if (refreshSessionClients) {
                    refreshDeviceListUi(sessionClients);
                } else {
                    devicesListView.refresh();
                }
                applyRowsRefreshAfterStateChange(catalogChanged);
                refreshDeviceHistoryIfOpen();
            });
        });
    }

    private String resolveEffectiveClientId(List<ClientDevice> sessionClients, String preferredClientId) {
        if (preferredClientId != null) {
            for (ClientDevice dev : sessionClients) {
                if (dev.clientId().equals(preferredClientId)) {
                    return preferredClientId;
                }
            }
        }
        String activeId = syncDecisionService.getActiveClientId();
        if (activeId != null) {
            for (ClientDevice dev : sessionClients) {
                if (dev.clientId().equals(activeId)) {
                    return activeId;
                }
            }
        }
        return sessionClients.isEmpty() ? null : sessionClients.get(0).clientId();
    }

    private void applyRowsRefreshAfterStateChange(boolean catalogChanged) {
        ShareStatusFilter activeFilter = shareFilterComboBox.getValue();
        if (catalogChanged || (activeFilter != null && activeFilter != ShareStatusFilter.ALL)) {
            rebuildBookRowsPreservingSelection();
        } else {
            updateDeliveryColumnInPlace();
        }
    }

    private void refreshDeviceHistoryIfOpen() {
        if (deviceHistoryDialog != null && deviceHistoryDialog.isShowing()) {
            deviceHistoryDialog.refreshLiveIfShowing();
        }
    }

    private void rebuildBookRowsPreservingSelection() {
        BookTableRow previouslySelected = booksTable.getSelectionModel().getSelectedItem();
        String selectedUid = previouslySelected != null ? previouslySelected.getBookUid() : null;

        String query = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        String selectedFormat = formatFilterComboBox.getValue();
        CalibreLibrary selectedLibrary = libraryComboBox.getValue();
        ShareStatusFilter shareFilter = shareFilterComboBox.getValue();
        ClientDevice selectedDevice = devicesListView.getSelectionModel().getSelectedItem();

        List<BookTableRow> rows = allBooks.stream()
                .filter(entry -> selectedLibrary == null
                        || selectedLibrary.id() == ALL_LIBRARIES_ID
                        || entry.libraryId() == selectedLibrary.id())
                .filter(entry -> selectedFormat == null || "ALL".equals(selectedFormat)
                        || entry.format().name().equalsIgnoreCase(selectedFormat))
                .filter(entry -> query.isEmpty()
                        || entry.title().toLowerCase(Locale.ROOT).contains(query)
                        || entry.authorsDisplay().toLowerCase(Locale.ROOT).contains(query)
                        || entry.targetFileName().toLowerCase(Locale.ROOT).contains(query)
                        || (entry.series() != null && entry.series().toLowerCase(Locale.ROOT).contains(query)))
                .filter(entry -> {
                    int totalDevices = deliveredDeviceCounts.getOrDefault(entry.bookUid(), 0);
                    BookSyncState state = resolveBookState(entry, selectedDevice, totalDevices);
                    return BookSyncStateResolver.matchesFilter(
                            shareFilter, entry, state, selectedDevice, totalDevices);
                })
                .map(entry -> {
                    int totalDevices = deliveredDeviceCounts.getOrDefault(entry.bookUid(), 0);
                    BookSyncState state = resolveBookState(entry, selectedDevice, totalDevices);
                    String deliveryText = formatDeliveryStatus(entry, state, selectedDevice, totalDevices);
                    BookTableRow row = new BookTableRow(
                            entry.bookUid(),
                            entry.title(),
                            entry.authorsDisplay(),
                            entry.format().name(),
                            entry.libraryName(),
                            entry.targetFileName(),
                            entry.calibreLastModified() != null
                                    ? BookSyncUiSupport.TIME_FMT.format(entry.calibreLastModified()) : "",
                            deliveryText,
                            state,
                            entry.sharedEnabled()
                    );
                    row.sharedProperty().addListener((obs, oldVal, newVal) -> {
                        if (transferInProgress) {
                            return;
                        }
                        backgroundExecutor.submit(() -> {
                            catalogService.setBookSharedEnabled(entry.bookUid(), newVal);
                            List<BookEntry> updatedCatalog = catalogService.getCatalog();
                            Platform.runLater(() -> {
                                setCatalogSnapshot(updatedCatalog);
                                applyRowsRefreshAfterStateChange(false);
                                refreshDeviceHistoryIfOpen();
                            });
                        });
                    });
                    return row;
                })
                .toList();

        displayedRows.setAll(rows);
        if (selectedUid != null) {
            for (BookTableRow row : displayedRows) {
                if (row.getBookUid().equals(selectedUid)) {
                    booksTable.getSelectionModel().select(row);
                    break;
                }
            }
        }
        updateSummaryLabels();
    }

    /**
     * Updates per-device delivery labels and visual sync states in place so book checkbox
     * selections and the user's selected row remain unchanged when switching active devices.
     */
    private void updateDeliveryColumnInPlace() {
        ClientDevice selectedDevice = devicesListView.getSelectionModel().getSelectedItem();
        for (BookTableRow row : displayedRows) {
            BookEntry entry = allBooksByUid.get(row.getBookUid());
            if (entry == null) {
                continue;
            }
            int totalDevices = deliveredDeviceCounts.getOrDefault(entry.bookUid(), 0);
            BookSyncState state = resolveBookState(entry, selectedDevice, totalDevices);
            row.syncStateProperty().set(state);
            row.deliveryStatusProperty().set(formatDeliveryStatus(entry, state, selectedDevice, totalDevices));
        }
        updateSummaryLabels();
    }

    private BookSyncState resolveBookState(BookEntry entry, ClientDevice selectedDevice, int totalDevices) {
        if (selectedDevice != null
                && selectedDevice.clientId().equals(activeTransferClientId)
                && entry.bookUid().equals(activeTransferBookUid)) {
            return BookSyncState.TRANSFERRING;
        }
        DeliveryRecord rec = selectedDevice != null ? selectedDeviceDeliveries.get(entry.bookUid()) : null;
        return BookSyncStateResolver.resolveState(
                entry,
                selectedDevice,
                rec,
                selectedDeviceQueuedBooks,
                totalDevices
        );
    }

    private String formatDeliveryStatus(
            BookEntry entry,
            BookSyncState state,
            ClientDevice selectedDevice,
            int totalDevices
    ) {
        DeliveryRecord rec = selectedDevice != null ? selectedDeviceDeliveries.get(entry.bookUid()) : null;
        return BookSyncUiSupport.formatDeliveryStatus(i18n, entry, state, selectedDevice, rec, totalDevices);
    }

    private void updateSummaryLabels() {
        long sharedCount = allBooks.stream().filter(BookEntry::sharedEnabled).count();
        bookCountLabel.setText(i18n.get("label.bookCount", displayedRows.size(), allBooks.size(), sharedCount));

        ClientDevice selectedDevice = devicesListView.getSelectionModel().getSelectedItem();
        if (selectedDevice == null) {
            long neverShared = allBooks.stream()
                    .filter(BookEntry::sharedEnabled)
                    .filter(b -> deliveredDeviceCounts.getOrDefault(b.bookUid(), 0) == 0)
                    .count();
            deviceSummaryLabel.setText(i18n.get("label.generalSummary", neverShared));
        } else {
            int newCount = 0;
            int outdatedCount = 0;
            int queuedCount = 0;
            for (BookEntry entry : allBooks) {
                int totalDevices = deliveredDeviceCounts.getOrDefault(entry.bookUid(), 0);
                BookSyncState state = resolveBookState(entry, selectedDevice, totalDevices);
                switch (state) {
                    case NEW -> newCount++;
                    case OUTDATED -> outdatedCount++;
                    case QUEUED -> queuedCount++;
                    default -> {
                    }
                }
            }
            deviceSummaryLabel.setText(i18n.get("label.deviceSummary", newCount, outdatedCount, queuedCount));
        }
    }

    @FXML
    private void onToggleServer() {
        if (httpServer.isRunning()) {
            resetTransferBarToIdle();
            backgroundExecutor.submit(() -> {
                httpServer.stop();
                Platform.runLater(this::updateServerStatusUi);
            });
            return;
        }
        int port;
        try {
            port = Integer.parseInt(portField.getText().trim());
            if (port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException e) {
            setStatusInfo(i18n.get("error.invalidPort"));
            return;
        }
        appConfig = appConfig.withPort(port);
        saveConfigAsync(appConfig);
        startServerAsync(port);
    }

    private void startServerAsync(int port) {
        backgroundExecutor.submit(() -> {
            try {
                httpServer.start(port);
                Platform.runLater(this::updateServerStatusUi);
            } catch (Exception e) {
                Platform.runLater(() -> {
                    setStatusInfo(i18n.get("error.serverStart", e.getMessage()));
                    appendLog("ERROR: " + e.getMessage());
                    updateServerStatusUi();
                });
            }
        });
    }

    @FXML
    private void onCopyUrl() {
        String selectedUrl = addressComboBox.getValue();
        if (selectedUrl == null || selectedUrl.isBlank()) {
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(selectedUrl);
        Clipboard.getSystemClipboard().setContent(content);
        setStatusInfo(i18n.get("status.copied"));
    }

    @FXML
    private void onNewPin() {
        String newPin = pinSessionManager.rotatePinManually();
        syncDecisionService.clearSessionClients();

        updatePinDisplay(newPin);
        resetTransferBarToIdle();
        refreshGeneration.incrementAndGet();
        updatingDeviceList = true;
        try {
            devicesListView.getSelectionModel().clearSelection();
            deviceItems.clear();
            devicesListView.refresh();
        } finally {
            updatingDeviceList = false;
        }
        selectedDeviceDeliveries = Map.of();
        selectedDeviceQueuedBooks = Set.of();

        applyRowsRefreshAfterStateChange(false);
        refreshDeviceHistoryIfOpen();
        setStatusInfo(i18n.get("status.pinRotatedDisconnected"));
        appendLog("PIN rotated manually — active device sessions disconnected and cleared");
    }

    @FXML
    private void onAddLibrary() {
        if (transferInProgress) {
            setStatusInfo(i18n.get("status.transferLocked"));
            return;
        }
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle(i18n.get("dialog.selectLibraryTitle"));
        File selected = chooser.showDialog(stage);
        if (selected == null) {
            return;
        }
        Alert scanDialog = showScanningDialog();
        setStatusInfo(i18n.get("status.scanning"));
        backgroundExecutor.submit(() -> {
            try {
                CalibreLibrary lib = catalogService.addLibrary(selected.getName(), selected.toPath());
                List<CalibreLibrary> libs = catalogService.listLibraries();
                List<BookEntry> books = catalogService.getCatalog();
                Map<String, Integer> counts = syncDecisionService.countDeliveredClientsByBookUid();
                Platform.runLater(() -> {
                    closeScanningDialog(scanDialog);
                    populateLibrariesCombo(libs, lib.id());
                    deliveredDeviceCounts = counts;
                    setCatalogSnapshot(books);
                    rebuildBookRowsPreservingSelection();
                    refreshDeviceHistoryIfOpen();
                    setStatusInfo(i18n.get("status.ready"));
                    appendLog("Added Calibre library: " + lib.rootPath());
                });
            } catch (IOException e) {
                Platform.runLater(() -> {
                    closeScanningDialog(scanDialog);
                    setStatusInfo(i18n.get("error.libraryLoad", e.getMessage()));
                    appendLog("ERROR: " + e.getMessage());
                });
            }
        });
    }

    @FXML
    private void onRemoveLibrary() {
        if (transferInProgress) {
            setStatusInfo(i18n.get("status.transferLocked"));
            return;
        }
        CalibreLibrary selected = libraryComboBox.getSelectionModel().getSelectedItem();
        if (selected == null || selected.id() == ALL_LIBRARIES_ID) {
            return;
        }
        Alert scanDialog = showScanningDialog();
        setStatusInfo(i18n.get("status.scanning"));
        backgroundExecutor.submit(() -> {
            try {
                catalogService.removeLibrary(selected.id());
                List<CalibreLibrary> libs = catalogService.listLibraries();
                List<BookEntry> books = catalogService.getCatalog();
                Map<String, Integer> counts = syncDecisionService.countDeliveredClientsByBookUid();
                Platform.runLater(() -> {
                    closeScanningDialog(scanDialog);
                    populateLibrariesCombo(libs, null);
                    deliveredDeviceCounts = counts;
                    setCatalogSnapshot(books);
                    rebuildBookRowsPreservingSelection();
                    refreshDeviceHistoryIfOpen();
                    setStatusInfo(i18n.get("status.ready"));
                    appendLog("Removed library: " + selected.name());
                });
            } catch (IOException e) {
                Platform.runLater(() -> {
                    closeScanningDialog(scanDialog);
                    appendLog("ERROR: " + e.getMessage());
                });
            }
        });
    }

    @FXML
    private void onRefreshCatalog() {
        if (transferInProgress) {
            setStatusInfo(i18n.get("status.transferLocked"));
            return;
        }
        scanCatalogAsync(true);
    }

    @FXML
    private void onForceFullSync() {
        if (transferInProgress) {
            setStatusInfo(i18n.get("status.transferLocked"));
            return;
        }
        ClientDevice device = devicesListView.getSelectionModel().getSelectedItem();
        if (device == null) {
            setStatusInfo(i18n.get("error.selectDeviceFirst"));
            return;
        }
        backgroundExecutor.submit(() -> {
            syncDecisionService.setForceFullSync(device.clientId(), true);
            Platform.runLater(() -> {
                setStatusInfo(i18n.get("status.forceQueued", device.deviceName()));
                appendLog("Queued force full sync for " + device.deviceName());
                refreshLiveStateAsync(true);
            });
        });
    }

    @FXML
    private void onShareBookToDevice() {
        if (transferInProgress) {
            setStatusInfo(i18n.get("status.transferLocked"));
            return;
        }
        ClientDevice device = devicesListView.getSelectionModel().getSelectedItem();
        BookTableRow row = booksTable.getSelectionModel().getSelectedItem();
        if (device == null || row == null) {
            setStatusInfo(i18n.get("error.selectBookAndDevice"));
            return;
        }
        backgroundExecutor.submit(() -> {
            syncDecisionService.queueBookForClient(device.clientId(), row.getBookUid());
            Platform.runLater(() -> {
                setStatusInfo(i18n.get("status.bookQueuedForDevice", row.titleProperty().get(), device.deviceName()));
                appendLog("Queued '" + row.titleProperty().get() + "' for " + device.deviceName());
                refreshLiveStateAsync(false);
            });
        });
    }

    @FXML
    private void onOpenDeviceHistory() {
        ClientDevice selected = devicesListView.getSelectionModel().getSelectedItem();
        openDeviceHistoryDialog(selected != null ? selected.clientId() : null);
    }

    private void openDeviceHistoryDialog(String preselectClientId) {
        if (deviceHistoryDialog == null) {
            deviceHistoryDialog = new DeviceHistoryDialog(
                    stage,
                    i18n,
                    catalogService,
                    syncDecisionService,
                    backgroundExecutor,
                    () -> activeTransferBookUid != null
                            ? new DeviceHistoryDialog.ActiveTransferInfo(activeTransferClientId, activeTransferBookUid)
                            : null,
                    () -> transferInProgress,
                    () -> Platform.runLater(() -> refreshLiveStateAsync(true))
            );
        }
        deviceHistoryDialog.showOrFocus(preselectClientId);
    }

    @FXML
    private void onOpenLogDialog() {
        if (logViewerDialog == null) {
            logViewerDialog = new LogViewerDialog(stage, i18n, logArea.textProperty());
        }
        logViewerDialog.showOrFocus();
    }

    @FXML
    private void onClearLog() {
        logArea.clear();
    }

    @FXML
    private void onShowHelp() {
        Alert dialog = new Alert(Alert.AlertType.INFORMATION);
        dialog.setTitle(i18n.get("dialog.helpTitle"));
        dialog.setHeaderText(null);
        if (stage != null && stage.isShowing()) {
            dialog.initOwner(stage);
        }
        dialog.setResizable(true);

        TextArea helpArea = new TextArea(i18n.loadHelpText());
        helpArea.setEditable(false);
        helpArea.setWrapText(true);
        helpArea.setPrefWidth(680);
        helpArea.setPrefHeight(500);
        helpArea.setStyle("-fx-font-family: 'System'; -fx-font-size: 13px;");

        dialog.getDialogPane().setContent(helpArea);
        dialog.show();
    }

    private void onServerEvent(ServerEvent event) {
        Platform.runLater(() -> {
            String clientSuffix = event.clientId() != null ? " [" + event.clientId() + "]" : "";
            appendLog(event.type() + clientSuffix + ": " + event.details());
            updateLiveTransferState(event);

            if (event.type() == ServerEvent.Type.SYNC_STARTED
                    || event.type() == ServerEvent.Type.BOOK_ACKED
                    || event.type() == ServerEvent.Type.SYNC_COMPLETED
                    || event.type() == ServerEvent.Type.SYNC_TIMED_OUT) {
                refreshLiveStateAsync(true);
            } else if (event.type() == ServerEvent.Type.BOOK_DOWNLOADED) {
                updateDeliveryColumnInPlace();
                refreshDeviceHistoryIfOpen();
            } else if (event.type() == ServerEvent.Type.SERVER_STOPPED) {
                resetTransferBarToIdle();
            }
        });
    }

    private void updateLiveTransferState(ServerEvent event) {
        switch (event.type()) {
            case SYNC_STARTED -> {
                if (event.totalCount() > 0) {
                    activeTransferClientId = event.clientId();
                    activeTransferDeviceLabel = resolveDeviceLabel(event.clientId());
                    activeTransferBookUid = null;
                    transferTotalCount = event.totalCount();
                    transferAckedCount = 0;
                    transferFailedCount = 0;
                    transferInProgress = true;
                    setTransferBarActive(true);
                    applyTransferUiLock(true);
                    transferStatusLabel.setText(i18n.get("transfer.starting", activeTransferDeviceLabel, transferTotalCount));
                    transferProgressBar.setProgress(0.0);
                    transferCountersLabel.setText(i18n.get("transfer.counters", 0, 0));
                }
            }
            case BOOK_DOWNLOADED -> {
                if (event.clientId() != null) {
                    activeTransferClientId = event.clientId();
                    activeTransferDeviceLabel = resolveDeviceLabel(event.clientId());
                }
                activeTransferBookUid = event.bookUid();
                if (event.totalCount() > 0) {
                    transferTotalCount = event.totalCount();
                }
                transferInProgress = true;
                setTransferBarActive(true);
                applyTransferUiLock(true);
                int currentIdx = Math.min(
                        transferAckedCount + transferFailedCount + 1,
                        Math.max(1, transferTotalCount)
                );
                String bookLabel = event.fileName() != null ? event.fileName() : event.details();
                transferStatusLabel.setText(i18n.get(
                        "transfer.inProgress",
                        activeTransferDeviceLabel != null ? activeTransferDeviceLabel : "-",
                        currentIdx,
                        Math.max(1, transferTotalCount),
                        bookLabel
                ));
                double progress = transferTotalCount > 0
                        ? (double) (transferAckedCount + transferFailedCount) / transferTotalCount
                        : ProgressBar.INDETERMINATE_PROGRESS;
                transferProgressBar.setProgress(Math.min(1.0, Math.max(0.0, progress)));
                transferCountersLabel.setText(i18n.get("transfer.counters", transferAckedCount, transferFailedCount));
            }
            case BOOK_ACKED -> {
                if (Boolean.TRUE.equals(event.ok())) {
                    transferAckedCount = Math.max(transferAckedCount + 1, event.completedCount());
                } else {
                    transferFailedCount++;
                }
                if (event.totalCount() > 0) {
                    transferTotalCount = event.totalCount();
                }
                if (event.bookUid() != null && event.bookUid().equals(activeTransferBookUid)) {
                    activeTransferBookUid = null;
                }
                double progress = transferTotalCount > 0
                        ? (double) (transferAckedCount + transferFailedCount) / transferTotalCount
                        : 1.0;
                transferProgressBar.setProgress(Math.min(1.0, Math.max(0.0, progress)));
                transferCountersLabel.setText(i18n.get("transfer.counters", transferAckedCount, transferFailedCount));
            }
            case SYNC_COMPLETED -> {
                String label = activeTransferDeviceLabel != null
                        ? activeTransferDeviceLabel
                        : resolveDeviceLabel(event.clientId());
                int finalAcked = Math.max(transferAckedCount, event.completedCount());
                activeTransferBookUid = null;
                activeTransferClientId = null;
                transferInProgress = false;
                setTransferBarActive(false);
                applyTransferUiLock(false);
                transferStatusLabel.setText(i18n.get("transfer.completed", label, finalAcked, transferFailedCount));
                transferProgressBar.setProgress(1.0);
                transferCountersLabel.setText(i18n.get("transfer.counters", finalAcked, transferFailedCount));
            }
            case SYNC_TIMED_OUT -> {
                String label = activeTransferDeviceLabel != null
                        ? activeTransferDeviceLabel
                        : resolveDeviceLabel(event.clientId());
                activeTransferBookUid = null;
                activeTransferClientId = null;
                transferInProgress = false;
                setTransferBarActive(false);
                applyTransferUiLock(false);
                transferStatusLabel.setText(i18n.get("transfer.timedOut", label));
                transferProgressBar.setProgress(0.0);
                transferCountersLabel.setText(i18n.get("transfer.counters", transferAckedCount, transferFailedCount));
                setStatusInfo(i18n.get("transfer.timedOut", label));
            }
            default -> {
            }
        }
    }

    private String resolveDeviceLabel(String clientId) {
        if (clientId == null) {
            return "-";
        }
        for (ClientDevice dev : deviceItems) {
            if (dev.clientId().equals(clientId)) {
                return dev.displayLabel();
            }
        }
        return syncDecisionService.findClient(clientId)
                .map(ClientDevice::displayLabel)
                .orElse(clientId);
    }

    private void resetTransferBarToIdle() {
        activeTransferClientId = null;
        activeTransferDeviceLabel = null;
        activeTransferBookUid = null;
        transferTotalCount = 0;
        transferAckedCount = 0;
        transferFailedCount = 0;
        transferInProgress = false;
        setTransferBarActive(false);
        applyTransferUiLock(false);
        transferStatusLabel.setText(i18n.get("transfer.idle"));
        transferProgressBar.setProgress(0.0);
        transferCountersLabel.setText("");
    }

    private void setTransferBarActive(boolean active) {
        transferBar.getStyleClass().remove("transfer-bar-active");
        if (active) {
            transferBar.getStyleClass().add("transfer-bar-active");
        }
    }

    private void appendLog(String message) {
        String line = "[" + LOG_TIME_FMT.format(Instant.now()) + "] " + message + "\n";
        logArea.appendText(line);
        logArea.setScrollTop(Double.MAX_VALUE);
    }

    private void setStatusInfo(String text) {
        statusInfoLabel.setText(text);
    }

    private void saveConfigAsync(AppConfig config) {
        backgroundExecutor.submit(() -> {
            try {
                configStore.save(config);
            } catch (IOException ignored) {
            }
        });
    }
}
