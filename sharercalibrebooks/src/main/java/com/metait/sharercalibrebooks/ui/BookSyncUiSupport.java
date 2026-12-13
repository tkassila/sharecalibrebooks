package com.metait.sharercalibrebooks.ui;

import com.metait.sharercalibrebooks.i18n.I18n;
import com.metait.sharercalibrebooks.model.BookEntry;
import com.metait.sharercalibrebooks.model.BookSyncState;
import com.metait.sharercalibrebooks.model.ClientDevice;
import com.metait.sharercalibrebooks.model.DeliveryRecord;
import javafx.beans.value.ChangeListener;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Shared JavaFX styling and delivery-status formatting helpers used by both the main view
 * and the per-device book history dialog.
 */
public final class BookSyncUiSupport {

    public static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private static final List<String> ROW_STATE_STYLES = List.of(
            "book-row-transferring",
            "book-row-new",
            "book-row-outdated",
            "book-row-queued",
            "book-row-excluded"
    );

    private static final List<String> CELL_STATE_STYLES = List.of(
            "status-cell-transferring",
            "status-cell-new",
            "status-cell-outdated",
            "status-cell-queued",
            "status-cell-uptodate",
            "status-cell-excluded"
    );

    private BookSyncUiSupport() {
    }

    public static void installStateRowFactory(TableView<BookTableRow> table) {
        table.setRowFactory(tv -> new TableRow<>() {
            private BookTableRow boundRow;
            private final ChangeListener<BookSyncState> stateListener =
                    (obs, oldState, newState) -> applyRowStyle(this, newState);

            @Override
            protected void updateItem(BookTableRow item, boolean empty) {
                if (boundRow != null) {
                    boundRow.syncStateProperty().removeListener(stateListener);
                    boundRow = null;
                }
                super.updateItem(item, empty);
                if (empty || item == null) {
                    getStyleClass().removeAll(ROW_STATE_STYLES);
                } else {
                    boundRow = item;
                    boundRow.syncStateProperty().addListener(stateListener);
                    applyRowStyle(this, item.syncStateProperty().get());
                }
            }
        });
    }

    public static void installDeliveryStatusCellFactory(TableColumn<BookTableRow, String> column) {
        column.setCellFactory(col -> new TableCell<>() {
            private BookTableRow boundRow;
            private final ChangeListener<BookSyncState> stateListener =
                    (obs, oldState, newState) -> applyCellStyle(this, newState);

            @Override
            protected void updateItem(String text, boolean empty) {
                if (boundRow != null) {
                    boundRow.syncStateProperty().removeListener(stateListener);
                    boundRow = null;
                }
                super.updateItem(text, empty);
                if (empty || text == null || getTableRow() == null || getTableRow().getItem() == null) {
                    setText(null);
                    getStyleClass().removeAll(CELL_STATE_STYLES);
                } else {
                    setText(text);
                    boundRow = getTableRow().getItem();
                    boundRow.syncStateProperty().addListener(stateListener);
                    applyCellStyle(this, boundRow.syncStateProperty().get());
                }
            }
        });
    }

    public static void applyRowStyle(TableRow<BookTableRow> row, BookSyncState state) {
        row.getStyleClass().removeAll(ROW_STATE_STYLES);
        if (state == null) {
            return;
        }
        switch (state) {
            case TRANSFERRING -> row.getStyleClass().add("book-row-transferring");
            case NEW, NO_DEVICE_NEVER_SHARED -> row.getStyleClass().add("book-row-new");
            case OUTDATED -> row.getStyleClass().add("book-row-outdated");
            case QUEUED -> row.getStyleClass().add("book-row-queued");
            case EXCLUDED -> row.getStyleClass().add("book-row-excluded");
            case UP_TO_DATE, NO_DEVICE_SHARED -> {
                // Default clean row appearance
            }
        }
    }

    public static void applyCellStyle(TableCell<BookTableRow, String> cell, BookSyncState state) {
        cell.getStyleClass().removeAll(CELL_STATE_STYLES);
        if (state == null) {
            return;
        }
        switch (state) {
            case TRANSFERRING -> cell.getStyleClass().add("status-cell-transferring");
            case NEW, NO_DEVICE_NEVER_SHARED -> cell.getStyleClass().add("status-cell-new");
            case OUTDATED -> cell.getStyleClass().add("status-cell-outdated");
            case QUEUED -> cell.getStyleClass().add("status-cell-queued");
            case UP_TO_DATE, NO_DEVICE_SHARED -> cell.getStyleClass().add("status-cell-uptodate");
            case EXCLUDED -> cell.getStyleClass().add("status-cell-excluded");
        }
    }

    public static String formatDeliveryStatus(
            I18n i18n,
            BookEntry entry,
            BookSyncState state,
            ClientDevice selectedDevice,
            DeliveryRecord rec,
            int totalDevices
    ) {
        return switch (state) {
            case TRANSFERRING -> i18n.get("delivery.transferring");
            case EXCLUDED -> i18n.get("delivery.excluded");
            case NEW -> i18n.get("delivery.new");
            case OUTDATED -> rec != null
                    ? i18n.get("delivery.outdated", TIME_FMT.format(rec.sharedAt()))
                    : i18n.get("delivery.new");
            case UP_TO_DATE -> rec != null
                    ? i18n.get("delivery.upToDate", TIME_FMT.format(rec.sharedAt()))
                    : i18n.get("delivery.new");
            case QUEUED -> {
                if (selectedDevice != null && selectedDevice.forceFullSync()) {
                    yield rec != null
                            ? i18n.get("delivery.forceAllUpdate", TIME_FMT.format(rec.sharedAt()))
                            : i18n.get("delivery.forceAllNew");
                }
                yield rec != null
                        ? i18n.get("delivery.queuedUpdate", TIME_FMT.format(rec.sharedAt()))
                        : i18n.get("delivery.queuedNew");
            }
            case NO_DEVICE_NEVER_SHARED -> i18n.get("delivery.noDeviceNeverShared");
            case NO_DEVICE_SHARED -> i18n.get("delivery.noDeviceShared", totalDevices);
        };
    }
}
