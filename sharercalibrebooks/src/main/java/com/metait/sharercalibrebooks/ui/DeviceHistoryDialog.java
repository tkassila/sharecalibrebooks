package com.metait.sharercalibrebooks.ui;

import com.metait.sharercalibrebooks.i18n.I18n;
import com.metait.sharercalibrebooks.model.BookEntry;
import com.metait.sharercalibrebooks.model.BookSyncState;
import com.metait.sharercalibrebooks.model.ClientDevice;
import com.metait.sharercalibrebooks.model.DeliveryRecord;
import com.metait.sharercalibrebooks.model.ShareStatusFilter;
import com.metait.sharercalibrebooks.service.BookSyncStateResolver;
import com.metait.sharercalibrebooks.service.CatalogService;
import com.metait.sharercalibrebooks.service.SyncDecisionService;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Separator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.net.URL;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Dedicated per-device book status and history dialog (Option A).
 * Allows inspecting any previously connected (online or offline) device, filtering its book list
 * by sync state/format/search, queueing books or forcing a full sync for that device,
 * and removing obsolete offline devices from share_state.db.
 */
public final class DeviceHistoryDialog {

    private static final List<ShareStatusFilter> DEVICE_FILTER_OPTIONS = List.of(
            ShareStatusFilter.ALL,
            ShareStatusFilter.DEVICE_PENDING,
            ShareStatusFilter.DEVICE_NEW,
            ShareStatusFilter.DEVICE_OUTDATED,
            ShareStatusFilter.DEVICE_QUEUED,
            ShareStatusFilter.DEVICE_UP_TO_DATE,
            ShareStatusFilter.EXCLUDED
    );

    private final Stage dialogStage;
    private final I18n i18n;
    private final CatalogService catalogService;
    private final SyncDecisionService syncDecisionService;
    private final ExecutorService backgroundExecutor;
    private final Supplier<ActiveTransferInfo> activeTransferSupplier;
    private final Supplier<Boolean> transferLockedSupplier;
    private final Runnable onStateChanged;

    private final ObservableList<ClientDevice> historicalDevices = FXCollections.observableArrayList();
    private final ObservableList<BookTableRow> displayedRows = FXCollections.observableArrayList();

    private final ComboBox<ClientDevice> deviceComboBox = new ComboBox<>(historicalDevices);
    private final Label deviceDetailsLabel = new Label();
    private final Button refreshButton = new Button();
    private final Button deleteDeviceButton = new Button();

    private final TextField searchField = new TextField();
    private final ComboBox<String> formatComboBox = new ComboBox<>();
    private final ComboBox<ShareStatusFilter> statusFilterComboBox = new ComboBox<>();
    private final Label summaryLabel = new Label();

    private final TableView<BookTableRow> booksTable = new TableView<>(displayedRows);
    private final Button shareSelectedBookButton = new Button();
    private final Button forceAllButton = new Button();
    private final Label footerStatusLabel = new Label();
    private final Button closeButton = new Button();

    private volatile List<BookEntry> catalogBooks = List.of();
    private volatile Map<String, DeliveryRecord> selectedDeliveries = Map.of();
    private volatile Set<String> selectedQueuedUids = Set.of();
    private volatile Map<String, Integer> deliveryCountsByClient = Map.of();
    private volatile Map<String, Integer> deliveredDevicesByBookUid = Map.of();
    private volatile long totalSharedBookCount = 0;

    private final AtomicLong refreshGeneration = new AtomicLong();
    private boolean updatingDeviceCombo = false;

    public record ActiveTransferInfo(String clientId, String bookUid) {
    }

    public DeviceHistoryDialog(
            Stage owner,
            I18n i18n,
            CatalogService catalogService,
            SyncDecisionService syncDecisionService,
            ExecutorService backgroundExecutor,
            Supplier<ActiveTransferInfo> activeTransferSupplier,
            Supplier<Boolean> transferLockedSupplier,
            Runnable onStateChanged
    ) {
        this.i18n = i18n;
        this.catalogService = catalogService;
        this.syncDecisionService = syncDecisionService;
        this.backgroundExecutor = backgroundExecutor;
        this.activeTransferSupplier = activeTransferSupplier;
        this.transferLockedSupplier = transferLockedSupplier;
        this.onStateChanged = onStateChanged;

        this.dialogStage = new Stage();
        if (owner != null && owner.isShowing()) {
            dialogStage.initOwner(owner);
        }
        dialogStage.initModality(Modality.NONE);
        dialogStage.setTitle(i18n.get("dialog.deviceHistoryTitle"));
        dialogStage.setMinWidth(880);
        dialogStage.setMinHeight(560);

        BorderPane root = buildLayout();
        Scene scene = new Scene(root, 1040, 660);
        URL cssUrl = getClass().getResource("/com/metait/sharercalibrebooks/styles.css");
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }
        dialogStage.setScene(scene);
    }

    public void showOrFocus(String preselectClientId) {
        dialogStage.setTitle(i18n.get("dialog.deviceHistoryTitle"));
        refreshAllAsync(preselectClientId);
        if (!dialogStage.isShowing()) {
            dialogStage.show();
        }
        dialogStage.toFront();
        dialogStage.requestFocus();
    }

    public boolean isShowing() {
        return dialogStage.isShowing();
    }

    public void refreshLiveIfShowing() {
        if (!dialogStage.isShowing()) {
            return;
        }
        ClientDevice current = deviceComboBox.getSelectionModel().getSelectedItem();
        refreshAllAsync(current != null ? current.clientId() : null);
    }

    public void updateTransferLockState() {
        if (!dialogStage.isShowing()) {
            return;
        }
        updateDeviceDetails(deviceComboBox.getSelectionModel().getSelectedItem());
    }

    private boolean isTransferLocked() {
        return transferLockedSupplier != null && Boolean.TRUE.equals(transferLockedSupplier.get());
    }

    private BorderPane buildLayout() {
        // --- Top Bar: Device selector + metadata + refresh/delete ---
        Label selectLabel = new Label(i18n.get("dialog.deviceHistorySelect"));
        selectLabel.getStyleClass().add("section-title");

        deviceComboBox.setPrefWidth(420);
        deviceComboBox.setCellFactory(lv -> createDeviceListCell());
        deviceComboBox.setButtonCell(createDeviceListCell());
        deviceComboBox.setOnAction(e -> {
            if (updatingDeviceCombo) {
                return;
            }
            ClientDevice selected = deviceComboBox.getSelectionModel().getSelectedItem();
            updateDeviceDetails(selected);
            loadSelectedDeviceBooksAsync(selected);
        });

        refreshButton.setText(i18n.get("button.refresh"));
        refreshButton.setOnAction(e -> {
            ClientDevice selected = deviceComboBox.getSelectionModel().getSelectedItem();
            refreshAllAsync(selected != null ? selected.clientId() : null);
        });

        deleteDeviceButton.setText(i18n.get("button.deleteDevice"));
        deleteDeviceButton.getStyleClass().add("danger-button");
        deleteDeviceButton.setOnAction(e -> onDeleteSelectedDevice());

        Region topSpacer = new Region();
        HBox.setHgrow(topSpacer, Priority.ALWAYS);

        HBox deviceRow = new HBox(10, selectLabel, deviceComboBox, topSpacer, refreshButton, deleteDeviceButton);
        deviceRow.setAlignment(Pos.CENTER_LEFT);

        deviceDetailsLabel.setStyle("-fx-text-fill: #475569; -fx-font-size: 12px;");

        VBox headerBox = new VBox(6, deviceRow, deviceDetailsLabel);
        headerBox.getStyleClass().add("top-bar");

        // --- Filter Bar ---
        searchField.setPromptText(i18n.get("label.search"));
        searchField.setPrefWidth(250);
        HBox.setHgrow(searchField, Priority.SOMETIMES);
        searchField.textProperty().addListener((obs, oldVal, newVal) -> rebuildTableRows());

        Label formatLabel = new Label(i18n.get("label.format"));
        formatComboBox.setItems(FXCollections.observableArrayList("ALL", "EPUB", "PDF", "MOBI"));
        formatComboBox.setPrefWidth(95);
        formatComboBox.setCellFactory(lv -> createFormatCell());
        formatComboBox.setButtonCell(createFormatCell());
        formatComboBox.getSelectionModel().selectFirst();
        formatComboBox.setOnAction(e -> rebuildTableRows());

        Label statusLabel = new Label(i18n.get("label.shareFilter"));
        statusFilterComboBox.setItems(FXCollections.observableArrayList(DEVICE_FILTER_OPTIONS));
        statusFilterComboBox.setPrefWidth(310);
        statusFilterComboBox.setCellFactory(lv -> createFilterCell());
        statusFilterComboBox.setButtonCell(createFilterCell());
        statusFilterComboBox.getSelectionModel().select(ShareStatusFilter.ALL);
        statusFilterComboBox.setOnAction(e -> rebuildTableRows());

        Region filterSpacer = new Region();
        HBox.setHgrow(filterSpacer, Priority.ALWAYS);

        summaryLabel.getStyleClass().add("summary-pill");

        HBox filterBar = new HBox(
                10,
                searchField,
                formatLabel,
                formatComboBox,
                new Separator(javafx.geometry.Orientation.VERTICAL),
                statusLabel,
                statusFilterComboBox,
                filterSpacer,
                summaryLabel
        );
        filterBar.setAlignment(Pos.CENTER_LEFT);
        filterBar.getStyleClass().add("filter-bar");

        VBox topSection = new VBox(headerBox, filterBar);

        // --- Center: Per-device Books TableView ---
        TableColumn<BookTableRow, String> titleCol = new TableColumn<>(i18n.get("col.title"));
        titleCol.setPrefWidth(220);
        titleCol.setCellValueFactory(cell -> cell.getValue().titleProperty());

        TableColumn<BookTableRow, String> authorsCol = new TableColumn<>(i18n.get("col.authors"));
        authorsCol.setPrefWidth(150);
        authorsCol.setCellValueFactory(cell -> cell.getValue().authorsProperty());

        TableColumn<BookTableRow, String> formatCol = new TableColumn<>(i18n.get("col.format"));
        formatCol.setPrefWidth(70);
        formatCol.setCellValueFactory(cell -> cell.getValue().formatProperty());

        TableColumn<BookTableRow, String> libraryCol = new TableColumn<>(i18n.get("col.library"));
        libraryCol.setPrefWidth(115);
        libraryCol.setCellValueFactory(cell -> cell.getValue().libraryProperty());

        TableColumn<BookTableRow, String> fileCol = new TableColumn<>(i18n.get("col.targetFile"));
        fileCol.setPrefWidth(205);
        fileCol.setCellValueFactory(cell -> cell.getValue().targetFileNameProperty());

        TableColumn<BookTableRow, String> modifiedCol = new TableColumn<>(i18n.get("col.modified"));
        modifiedCol.setPrefWidth(120);
        modifiedCol.setCellValueFactory(cell -> cell.getValue().modifiedAtProperty());

        TableColumn<BookTableRow, String> statusCol = new TableColumn<>(i18n.get("col.delivered"));
        statusCol.setPrefWidth(195);
        statusCol.setCellValueFactory(cell -> cell.getValue().deliveryStatusProperty());
        BookSyncUiSupport.installDeliveryStatusCellFactory(statusCol);

        booksTable.getColumns().setAll(List.of(
                titleCol, authorsCol, formatCol, libraryCol, fileCol, modifiedCol, statusCol
        ));
        BookSyncUiSupport.installStateRowFactory(booksTable);

        VBox centerBox = new VBox(booksTable);
        VBox.setVgrow(booksTable, Priority.ALWAYS);
        centerBox.setPadding(new Insets(10, 12, 8, 12));

        // --- Bottom Bar: Per-device Actions ---
        shareSelectedBookButton.setText(i18n.get("button.shareBookToDevice"));
        shareSelectedBookButton.setOnAction(e -> onQueueSelectedBook());

        forceAllButton.setText(i18n.get("button.forceAll"));
        forceAllButton.getStyleClass().add("primary-button");
        forceAllButton.setOnAction(e -> onForceAllForDevice());

        footerStatusLabel.setStyle("-fx-text-fill: #475569;");

        Region bottomSpacer = new Region();
        HBox.setHgrow(bottomSpacer, Priority.ALWAYS);

        closeButton.setText(i18n.get("button.close"));
        closeButton.setOnAction(e -> dialogStage.close());

        HBox bottomBar = new HBox(
                10,
                shareSelectedBookButton,
                forceAllButton,
                footerStatusLabel,
                bottomSpacer,
                closeButton
        );
        bottomBar.setAlignment(Pos.CENTER_LEFT);
        bottomBar.setPadding(new Insets(8, 12, 12, 12));

        BorderPane root = new BorderPane();
        root.setTop(topSection);
        root.setCenter(centerBox);
        root.setBottom(bottomBar);
        return root;
    }

    private ListCell<ClientDevice> createDeviceListCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(ClientDevice device, boolean empty) {
                super.updateItem(device, empty);
                if (empty || device == null) {
                    setText(null);
                    return;
                }
                StringBuilder sb = new StringBuilder(device.displayLabel());
                sb.append(" ").append(formatConnectionBadge(device));
                if (device.forceFullSync()) {
                    sb.append(" ").append(i18n.get("device.forcePending"));
                }
                int delivered = deliveryCountsByClient.getOrDefault(device.clientId(), 0);
                sb.append(" — ").append(i18n.get("device.deliveredCount", delivered, totalSharedBookCount));
                setText(sb.toString());
            }
        };
    }

    private ListCell<String> createFormatCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText("ALL".equals(item) ? i18n.get("filter.allFormats") : item);
                }
            }
        };
    }

    private ListCell<ShareStatusFilter> createFilterCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(ShareStatusFilter item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : i18n.get(item.i18nKey()));
            }
        };
    }

    private String formatConnectionBadge(ClientDevice device) {
        String activeId = syncDecisionService.getActiveClientId();
        if (device.clientId().equals(activeId)) {
            return i18n.get("device.activeBadge");
        }
        if (syncDecisionService.isClientConnectedInSession(device.clientId())) {
            return i18n.get("device.connectedBadge");
        }
        return i18n.get("device.offlineBadge");
    }

    private void refreshAllAsync(String preferredClientId) {
        long gen = refreshGeneration.incrementAndGet();
        backgroundExecutor.submit(() -> {
            List<ClientDevice> allClients = syncDecisionService.listAllHistoricalClients();
            List<BookEntry> books = catalogService.getCatalog();
            Map<String, Integer> clientCounts = syncDecisionService.countDeliveriesByClientId();
            Map<String, Integer> bookCounts = syncDecisionService.countDeliveredClientsByBookUid();
            long sharedTotal = books.stream().filter(BookEntry::sharedEnabled).count();

            ClientDevice target = null;
            if (preferredClientId != null) {
                for (ClientDevice dev : allClients) {
                    if (dev.clientId().equals(preferredClientId)) {
                        target = dev;
                        break;
                    }
                }
            }
            if (target == null && !allClients.isEmpty()) {
                target = allClients.get(0);
            }

            Map<String, DeliveryRecord> deliveries = new HashMap<>();
            Set<String> queued = Set.of();
            if (target != null) {
                for (DeliveryRecord rec : syncDecisionService.listDeliveriesForClient(target.clientId())) {
                    deliveries.put(rec.bookUid(), rec);
                }
                queued = syncDecisionService.listQueuedBookUidsForClient(target.clientId());
            }

            ClientDevice finalTarget = target;
            Set<String> finalQueued = queued;
            Platform.runLater(() -> {
                if (gen != refreshGeneration.get()) {
                    return;
                }
                catalogBooks = books;
                totalSharedBookCount = sharedTotal;
                deliveryCountsByClient = clientCounts;
                deliveredDevicesByBookUid = bookCounts;
                selectedDeliveries = deliveries;
                selectedQueuedUids = finalQueued;

                updatingDeviceCombo = true;
                try {
                    historicalDevices.setAll(allClients);
                    deviceComboBox.setButtonCell(createDeviceListCell());
                    if (finalTarget != null) {
                        deviceComboBox.getSelectionModel().select(finalTarget);
                    } else {
                        deviceComboBox.getSelectionModel().clearSelection();
                    }
                } finally {
                    updatingDeviceCombo = false;
                }

                updateDeviceDetails(finalTarget);
                rebuildTableRows();
            });
        });
    }

    private void loadSelectedDeviceBooksAsync(ClientDevice device) {
        long gen = refreshGeneration.incrementAndGet();
        backgroundExecutor.submit(() -> {
            Map<String, Integer> clientCounts = syncDecisionService.countDeliveriesByClientId();
            Map<String, Integer> bookCounts = syncDecisionService.countDeliveredClientsByBookUid();
            Map<String, DeliveryRecord> deliveries = new HashMap<>();
            Set<String> queued = Set.of();
            if (device != null) {
                for (DeliveryRecord rec : syncDecisionService.listDeliveriesForClient(device.clientId())) {
                    deliveries.put(rec.bookUid(), rec);
                }
                queued = syncDecisionService.listQueuedBookUidsForClient(device.clientId());
            }
            Set<String> finalQueued = queued;
            Platform.runLater(() -> {
                if (gen != refreshGeneration.get()) {
                    return;
                }
                deliveryCountsByClient = clientCounts;
                deliveredDevicesByBookUid = bookCounts;
                selectedDeliveries = deliveries;
                selectedQueuedUids = finalQueued;
                updateDeviceDetails(device);
                rebuildTableRows();
            });
        });
    }

    private void updateDeviceDetails(ClientDevice device) {
        boolean locked = isTransferLocked();
        if (device == null) {
            deviceDetailsLabel.setText(i18n.get("dialog.deviceHistoryNoDevices"));
            deleteDeviceButton.setDisable(true);
            shareSelectedBookButton.setDisable(true);
            forceAllButton.setDisable(true);
            if (locked) {
                footerStatusLabel.setText(i18n.get("status.transferLocked"));
            }
            return;
        }
        boolean connected = syncDecisionService.isClientConnectedInSession(device.clientId());
        deleteDeviceButton.setDisable(locked || connected);
        shareSelectedBookButton.setDisable(locked);
        forceAllButton.setDisable(locked);
        if (locked) {
            footerStatusLabel.setText(i18n.get("status.transferLocked"));
        } else if (i18n.get("status.transferLocked").equals(footerStatusLabel.getText())) {
            footerStatusLabel.setText("");
        }

        int delivered = deliveryCountsByClient.getOrDefault(device.clientId(), 0);
        StringBuilder details = new StringBuilder();
        details.append(formatConnectionBadge(device));
        if (device.deviceModel() != null && !device.deviceModel().isBlank()) {
            details.append("  •  ").append(i18n.get("device.model", device.deviceModel()));
        }
        details.append("  •  ID: ").append(device.clientId());
        details.append("  •  ").append(i18n.get("device.deliveredCount", delivered, totalSharedBookCount));
        details.append("  •  ").append(i18n.get("device.lastSeen", BookSyncUiSupport.TIME_FMT.format(device.lastSeenAt())));
        deviceDetailsLabel.setText(details.toString());
    }

    private void rebuildTableRows() {
        ClientDevice selectedDevice = deviceComboBox.getSelectionModel().getSelectedItem();
        if (selectedDevice == null) {
            displayedRows.clear();
            summaryLabel.setText("");
            return;
        }

        BookTableRow prevSelected = booksTable.getSelectionModel().getSelectedItem();
        String prevUid = prevSelected != null ? prevSelected.getBookUid() : null;

        String query = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        String selectedFormat = formatComboBox.getValue();
        ShareStatusFilter filter = statusFilterComboBox.getValue();
        ActiveTransferInfo activeTransfer = activeTransferSupplier != null ? activeTransferSupplier.get() : null;

        int newCount = 0;
        int outdatedCount = 0;
        int queuedCount = 0;
        int upToDateCount = 0;

        for (BookEntry entry : catalogBooks) {
            int totalDevices = deliveredDevicesByBookUid.getOrDefault(entry.bookUid(), 0);
            BookSyncState state = resolveState(entry, selectedDevice, totalDevices, activeTransfer);
            switch (state) {
                case NEW -> newCount++;
                case OUTDATED -> outdatedCount++;
                case QUEUED, TRANSFERRING -> queuedCount++;
                case UP_TO_DATE -> upToDateCount++;
                default -> {
                }
            }
        }
        summaryLabel.setText(i18n.get("dialog.deviceHistorySummary", newCount, outdatedCount, queuedCount, upToDateCount));

        List<BookTableRow> rows = catalogBooks.stream()
                .filter(entry -> selectedFormat == null || "ALL".equals(selectedFormat)
                        || entry.format().name().equalsIgnoreCase(selectedFormat))
                .filter(entry -> query.isEmpty()
                        || entry.title().toLowerCase(Locale.ROOT).contains(query)
                        || entry.authorsDisplay().toLowerCase(Locale.ROOT).contains(query)
                        || entry.targetFileName().toLowerCase(Locale.ROOT).contains(query)
                        || (entry.series() != null && entry.series().toLowerCase(Locale.ROOT).contains(query)))
                .filter(entry -> {
                    int totalDevices = deliveredDevicesByBookUid.getOrDefault(entry.bookUid(), 0);
                    BookSyncState state = resolveState(entry, selectedDevice, totalDevices, activeTransfer);
                    return BookSyncStateResolver.matchesFilter(filter, entry, state, selectedDevice, totalDevices);
                })
                .map(entry -> {
                    int totalDevices = deliveredDevicesByBookUid.getOrDefault(entry.bookUid(), 0);
                    BookSyncState state = resolveState(entry, selectedDevice, totalDevices, activeTransfer);
                    DeliveryRecord rec = selectedDeliveries.get(entry.bookUid());
                    String statusText = BookSyncUiSupport.formatDeliveryStatus(
                            i18n, entry, state, selectedDevice, rec, totalDevices);
                    return new BookTableRow(
                            entry.bookUid(),
                            entry.title(),
                            entry.authorsDisplay(),
                            entry.format().name(),
                            entry.libraryName(),
                            entry.targetFileName(),
                            entry.calibreLastModified() != null
                                    ? BookSyncUiSupport.TIME_FMT.format(entry.calibreLastModified()) : "",
                            statusText,
                            state,
                            entry.sharedEnabled()
                    );
                })
                .toList();

        displayedRows.setAll(rows);
        if (prevUid != null) {
            for (BookTableRow row : displayedRows) {
                if (row.getBookUid().equals(prevUid)) {
                    booksTable.getSelectionModel().select(row);
                    break;
                }
            }
        }
    }

    private BookSyncState resolveState(
            BookEntry entry,
            ClientDevice selectedDevice,
            int totalDevices,
            ActiveTransferInfo activeTransfer
    ) {
        if (activeTransfer != null
                && selectedDevice != null
                && selectedDevice.clientId().equals(activeTransfer.clientId())
                && entry.bookUid().equals(activeTransfer.bookUid())) {
            return BookSyncState.TRANSFERRING;
        }
        DeliveryRecord rec = selectedDevice != null ? selectedDeliveries.get(entry.bookUid()) : null;
        return BookSyncStateResolver.resolveState(
                entry, selectedDevice, rec, selectedQueuedUids, totalDevices);
    }

    private void onQueueSelectedBook() {
        if (isTransferLocked()) {
            footerStatusLabel.setText(i18n.get("status.transferLocked"));
            return;
        }
        ClientDevice device = deviceComboBox.getSelectionModel().getSelectedItem();
        BookTableRow row = booksTable.getSelectionModel().getSelectedItem();
        if (device == null || row == null) {
            footerStatusLabel.setText(i18n.get("error.selectBookAndDevice"));
            return;
        }
        backgroundExecutor.submit(() -> {
            syncDecisionService.queueBookForClient(device.clientId(), row.getBookUid());
            Platform.runLater(() -> {
                footerStatusLabel.setText(
                        i18n.get("status.bookQueuedForDevice", row.titleProperty().get(), device.displayLabel()));
                loadSelectedDeviceBooksAsync(device);
                notifyMainView();
            });
        });
    }

    private void onForceAllForDevice() {
        if (isTransferLocked()) {
            footerStatusLabel.setText(i18n.get("status.transferLocked"));
            return;
        }
        ClientDevice device = deviceComboBox.getSelectionModel().getSelectedItem();
        if (device == null) {
            footerStatusLabel.setText(i18n.get("error.selectDeviceFirst"));
            return;
        }
        backgroundExecutor.submit(() -> {
            syncDecisionService.setForceFullSync(device.clientId(), true);
            Platform.runLater(() -> {
                footerStatusLabel.setText(i18n.get("status.forceQueued", device.displayLabel()));
                refreshAllAsync(device.clientId());
                notifyMainView();
            });
        });
    }

    private void onDeleteSelectedDevice() {
        if (isTransferLocked()) {
            footerStatusLabel.setText(i18n.get("status.transferLocked"));
            return;
        }
        ClientDevice device = deviceComboBox.getSelectionModel().getSelectedItem();
        if (device == null) {
            return;
        }
        if (syncDecisionService.isClientConnectedInSession(device.clientId())) {
            footerStatusLabel.setText(i18n.get("dialog.cannotDeleteActiveDevice"));
            return;
        }

        Alert confirm = new Alert(
                Alert.AlertType.CONFIRMATION,
                i18n.get("dialog.confirmDeleteDevice", device.displayLabel()),
                ButtonType.OK,
                ButtonType.CANCEL
        );
        confirm.setTitle(i18n.get("dialog.confirmDeleteDeviceTitle"));
        confirm.setHeaderText(null);
        confirm.initOwner(dialogStage);
        Optional<ButtonType> result = confirm.showAndWait();
        if (result.isEmpty() || result.get() != ButtonType.OK) {
            return;
        }

        backgroundExecutor.submit(() -> {
            boolean deleted = syncDecisionService.deleteHistoricalClient(device.clientId());
            Platform.runLater(() -> {
                if (deleted) {
                    footerStatusLabel.setText(i18n.get("status.deviceDeleted", device.displayLabel()));
                    refreshAllAsync(null);
                    notifyMainView();
                } else {
                    footerStatusLabel.setText(i18n.get("dialog.cannotDeleteActiveDevice"));
                }
            });
        });
    }

    private void notifyMainView() {
        if (onStateChanged != null) {
            onStateChanged.run();
        }
    }
}
