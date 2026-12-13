package com.metait.sharercalibrebooks;

import com.metait.sharercalibrebooks.config.AppConfig;
import com.metait.sharercalibrebooks.config.AppConfigStore;
import com.metait.sharercalibrebooks.i18n.I18n;
import com.metait.sharercalibrebooks.repository.CalibreReadOnlyRepository;
import com.metait.sharercalibrebooks.repository.ShareStateRepository;
import com.metait.sharercalibrebooks.server.BookHttpServer;
import com.metait.sharercalibrebooks.service.CatalogService;
import com.metait.sharercalibrebooks.service.FileHashService;
import com.metait.sharercalibrebooks.service.PinSessionManager;
import com.metait.sharercalibrebooks.service.SyncDecisionService;
import com.metait.sharercalibrebooks.ui.MainViewController;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Main JavaFX application entry point. Wires headless services and guarantees graceful shutdown.
 */
public class ShareCalibreBooksApplication extends Application {

    private ExecutorService backgroundExecutor;
    private ShareStateRepository stateRepository;
    private BookHttpServer httpServer;

    @Override
    public void start(Stage stage) throws IOException {
        Path configFile = AppConfigStore.defaultConfigDir().resolve("config.json");
        Path stateDbFile = AppConfigStore.defaultDataDir().resolve("share_state.db");

        AppConfigStore configStore = new AppConfigStore(configFile);
        AppConfig appConfig = configStore.load();
        I18n i18n = new I18n(appConfig.language());

        backgroundExecutor = Executors.newVirtualThreadPerTaskExecutor();
        stateRepository = new ShareStateRepository(stateDbFile);
        CatalogService catalogService = new CatalogService(
                new CalibreReadOnlyRepository(),
                stateRepository,
                new FileHashService()
        );
        SyncDecisionService syncDecisionService = new SyncDecisionService(catalogService, stateRepository);
        PinSessionManager pinSessionManager = new PinSessionManager();
        httpServer = new BookHttpServer(
                catalogService,
                syncDecisionService,
                pinSessionManager,
                appConfig.serverName()
        );

        FXMLLoader fxmlLoader = new FXMLLoader(
                ShareCalibreBooksApplication.class.getResource("sharecalibrebooks-view.fxml"));
        Scene scene = new Scene(fxmlLoader.load(), 1220, 780);
        var cssUrl = ShareCalibreBooksApplication.class.getResource("styles.css");
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }

        MainViewController controller = fxmlLoader.getController();
        controller.initServices(
                stage,
                i18n,
                configStore,
                appConfig,
                catalogService,
                syncDecisionService,
                pinSessionManager,
                httpServer,
                backgroundExecutor
        );

        stage.setTitle(i18n.get("app.title"));
        stage.setScene(scene);
        stage.setWidth(1220);
        stage.setHeight(780);
        stage.setMinWidth(960);
        stage.setMinHeight(620);
        stage.centerOnScreen();

        // Start catalog scan and HTTP server only after the main window is shown and rendered at normal size
        stage.setOnShown(event -> {
            javafx.animation.PauseTransition delay =
                    new javafx.animation.PauseTransition(javafx.util.Duration.millis(150));
            delay.setOnFinished(e -> controller.startUpAfterShow());
            delay.play();
        });
        stage.show();
    }

    @Override
    public void stop() {
        if (httpServer != null) {
            httpServer.stop();
        }
        if (backgroundExecutor != null) {
            backgroundExecutor.shutdownNow();
        }
        if (stateRepository != null) {
            stateRepository.close();
        }
    }
}
