package com.metait.sharercalibrebooks.ui;

import com.metait.sharercalibrebooks.i18n.I18n;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.net.URL;

/**
 * Scrollable non-blocking dialog for reading the full activity log and copying
 * either selected excerpts or the entire log to the system clipboard.
 */
public final class LogViewerDialog {

    private final Stage dialogStage;
    private final I18n i18n;
    private final ReadOnlyStringProperty sourceLogText;
    private final TextArea logTextArea = new TextArea();
    private final Button copySelectedButton = new Button();
    private final Button copyAllButton = new Button();
    private final Label feedbackLabel = new Label();
    private final Button closeButton = new Button();
    private final ChangeListener<String> logSyncListener;

    public LogViewerDialog(Stage owner, I18n i18n, ReadOnlyStringProperty sourceLogText) {
        this.i18n = i18n;
        this.sourceLogText = sourceLogText;

        this.dialogStage = new Stage();
        if (owner != null && owner.isShowing()) {
            dialogStage.initOwner(owner);
        }
        dialogStage.initModality(Modality.NONE);
        dialogStage.setTitle(i18n.get("dialog.logTitle"));
        dialogStage.setMinWidth(600);
        dialogStage.setMinHeight(380);

        BorderPane root = buildLayout();
        Scene scene = new Scene(root, 860, 540);
        URL cssUrl = getClass().getResource("/com/metait/sharercalibrebooks/styles.css");
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }
        dialogStage.setScene(scene);

        this.logSyncListener = (obs, oldVal, newVal) -> {
            if (dialogStage.isShowing()) {
                syncTextFromSource(false);
            }
        };
        this.sourceLogText.addListener(logSyncListener);
    }

    public void showOrFocus() {
        dialogStage.setTitle(i18n.get("dialog.logTitle"));
        feedbackLabel.setText("");
        syncTextFromSource(true);
        if (!dialogStage.isShowing()) {
            dialogStage.show();
        }
        dialogStage.toFront();
        dialogStage.requestFocus();
        Platform.runLater(this::configureScrollbar);
    }

    public boolean isShowing() {
        return dialogStage.isShowing();
    }

    public void dispose() {
        sourceLogText.removeListener(logSyncListener);
        if (dialogStage.isShowing()) {
            dialogStage.close();
        }
    }

    private BorderPane buildLayout() {
        logTextArea.setEditable(false);
        logTextArea.setWrapText(true);
        logTextArea.getStyleClass().add("log-area");
        logTextArea.skinProperty().addListener((obs, oldSkin, newSkin) -> configureScrollbar());
        logTextArea.selectedTextProperty().addListener((obs, oldSel, newSel) ->
                copySelectedButton.setDisable(newSel == null || newSel.isEmpty()));

        ScrollPane scrollPane = new ScrollPane(logTextArea);
        scrollPane.setFitToWidth(true);
        scrollPane.setFitToHeight(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.getStyleClass().add("log-scroll-pane");

        copySelectedButton.setText(i18n.get("button.copySelectedLog"));
        copySelectedButton.setDisable(true);
        copySelectedButton.setOnAction(e -> copySelectionToClipboard());

        copyAllButton.setText(i18n.get("button.copyAllLog"));
        copyAllButton.getStyleClass().add("primary-button");
        copyAllButton.setOnAction(e -> copyAllToClipboard());

        feedbackLabel.setStyle("-fx-text-fill: #475569;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        closeButton.setText(i18n.get("button.close"));
        closeButton.setOnAction(e -> dialogStage.close());

        HBox bottomBar = new HBox(10, copySelectedButton, copyAllButton, feedbackLabel, spacer, closeButton);
        bottomBar.setAlignment(Pos.CENTER_LEFT);
        bottomBar.setPadding(new Insets(10, 12, 12, 12));

        BorderPane root = new BorderPane();
        BorderPane.setMargin(scrollPane, new Insets(12, 12, 0, 12));
        root.setCenter(scrollPane);
        root.setBottom(bottomBar);
        return root;
    }

    private void syncTextFromSource(boolean scrollToBottom) {
        String latest = sourceLogText.get();
        String safeText = latest != null ? latest : "";
        String current = logTextArea.getText();
        if (!safeText.equals(current)) {
            int anchor = logTextArea.getAnchor();
            int caret = logTextArea.getCaretPosition();
            double previousScrollTop = logTextArea.getScrollTop();
            logTextArea.setText(safeText);
            if (scrollToBottom) {
                logTextArea.setScrollTop(Double.MAX_VALUE);
            } else if (anchor != caret && anchor <= safeText.length() && caret <= safeText.length()) {
                logTextArea.selectRange(anchor, caret);
                logTextArea.setScrollTop(previousScrollTop);
            } else {
                logTextArea.setScrollTop(Double.MAX_VALUE);
            }
        } else if (scrollToBottom) {
            logTextArea.setScrollTop(Double.MAX_VALUE);
        }
        copyAllButton.setDisable(safeText.isEmpty());
    }

    private void copySelectionToClipboard() {
        String selected = logTextArea.getSelectedText();
        if (selected == null || selected.isEmpty()) {
            return;
        }
        putClipboard(selected);
        feedbackLabel.setText(i18n.get("status.logCopiedSelection"));
    }

    private void copyAllToClipboard() {
        String all = logTextArea.getText();
        if (all == null || all.isEmpty()) {
            feedbackLabel.setText(i18n.get("status.logEmpty"));
            return;
        }
        putClipboard(all);
        feedbackLabel.setText(i18n.get("status.logCopiedAll"));
    }

    private static void putClipboard(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private void configureScrollbar() {
        Node inner = logTextArea.lookup(".scroll-pane");
        if (inner instanceof ScrollPane innerScroll) {
            innerScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.ALWAYS);
            innerScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        }
    }
}
