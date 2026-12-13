package com.metait.sharercalibrebooks.ui;

import com.metait.sharercalibrebooks.model.BookSyncState;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * TableView row model for a shareable Calibre book entry including its live sync state.
 */
public final class BookTableRow {

    private final String bookUid;
    private final StringProperty title = new SimpleStringProperty();
    private final StringProperty authors = new SimpleStringProperty();
    private final StringProperty format = new SimpleStringProperty();
    private final StringProperty library = new SimpleStringProperty();
    private final StringProperty targetFileName = new SimpleStringProperty();
    private final StringProperty modifiedAt = new SimpleStringProperty();
    private final StringProperty deliveryStatus = new SimpleStringProperty();
    private final ObjectProperty<BookSyncState> syncState = new SimpleObjectProperty<>();
    private final BooleanProperty shared = new SimpleBooleanProperty();

    public BookTableRow(
            String bookUid,
            String title,
            String authors,
            String format,
            String library,
            String targetFileName,
            String modifiedAt,
            String deliveryStatus,
            BookSyncState syncState,
            boolean shared
    ) {
        this.bookUid = bookUid;
        this.title.set(title);
        this.authors.set(authors);
        this.format.set(format);
        this.library.set(library);
        this.targetFileName.set(targetFileName);
        this.modifiedAt.set(modifiedAt);
        this.deliveryStatus.set(deliveryStatus);
        this.syncState.set(syncState);
        this.shared.set(shared);
    }

    public String getBookUid() {
        return bookUid;
    }

    public StringProperty titleProperty() {
        return title;
    }

    public StringProperty authorsProperty() {
        return authors;
    }

    public StringProperty formatProperty() {
        return format;
    }

    public StringProperty libraryProperty() {
        return library;
    }

    public StringProperty targetFileNameProperty() {
        return targetFileName;
    }

    public StringProperty modifiedAtProperty() {
        return modifiedAt;
    }

    public StringProperty deliveryStatusProperty() {
        return deliveryStatus;
    }

    public ObjectProperty<BookSyncState> syncStateProperty() {
        return syncState;
    }

    public BooleanProperty sharedProperty() {
        return shared;
    }
}
