package org.apiexplorer;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.image.Image;
import javafx.scene.layout.StackPane;
import javafx.stage.Screen;
import javafx.stage.Stage;
import lombok.extern.slf4j.Slf4j;
import org.apiexplorer.storage.DataDirectory;

import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/**
 * The window. It is shown at once, with a progress indicator, while the settings are read in the background.
 */
@Slf4j
public class DesktopApplication extends Application {

    /** Windows takes the closest one for the title bar, the taskbar and Alt+Tab. */
    private static final int[] ICON_SIZES = {16, 24, 32, 48, 64, 128, 256};

    private CompletableFuture<Components> components;

    @Override
    public void start(Stage stage) {
        final var progress = new ProgressIndicator();
        progress.setMaxSize(48, 48);

        stage.setTitle("API Explorer");
        for (final var size : ICON_SIZES) {
            stage.getIcons().add(new Image("/view/icon-" + size + ".png"));
        }
        stage.setMinWidth(760);
        stage.setMinHeight(520);
        stage.setScene(new Scene(new StackPane(progress)));
        showMaximized(stage);

        components = CompletableFuture.supplyAsync(() -> new Components(Path.of(System.getProperty(DataDirectory.PROPERTY))));
        components.whenComplete((created, error) -> Platform.runLater(() -> {
            if (error == null) {
                showMainView(stage, created);
            } else {
                showStartFailure(error);
            }
        }));
    }

    @Override
    public void stop() {
        if (components != null) {
            // Waits for a start in progress, so that a window closed early does not leave it half way
            components.handle((_, _) -> null).join();
        }
        // A thread of a library must not keep the process alive after the window is closed
        System.exit(0);
    }

    /**
     * Windows shows how a window grows from its usual size to the maximized one. So the usual size is at first the whole
     * screen, and becomes a smaller one only when the window is no longer maximized.
     */
    private static void showMaximized(Stage stage) {
        final var screen = Screen.getPrimary().getVisualBounds();
        stage.setX(screen.getMinX());
        stage.setY(screen.getMinY());
        stage.setWidth(screen.getWidth());
        stage.setHeight(screen.getHeight());
        stage.setMaximized(true);
        stage.maximizedProperty().addListener(new ChangeListener<>() {
            @Override
            public void changed(ObservableValue<? extends Boolean> property, Boolean before, Boolean maximized) {
                if (!maximized) {
                    property.removeListener(this);
                    // After JavaFX has finished with the change of the window
                    Platform.runLater(() -> {
                        stage.setWidth(Math.min(1100, screen.getWidth()));
                        stage.setHeight(Math.min(760, screen.getHeight()));
                        stage.centerOnScreen();
                    });
                }
            }
        });
        stage.show();
    }

    private void showMainView(Stage stage, Components created) {
        try {
            final var version = readVersion();
            final var view = created.createMainView(version);
            stage.getScene().getStylesheets().add("/view/application.css");
            stage.getScene().setRoot(view);
            log.info("API Explorer {} started in {} ms.", version, ManagementFactory.getRuntimeMXBean().getUptime());
        } catch (RuntimeException exception) {
            showStartFailure(exception);
        }
    }

    /**
     * The version in the manifest of the jar. There is none when the application runs from its sources.
     */
    private static String readVersion() {
        final var version = DesktopApplication.class.getPackage().getImplementationVersion();
        return version == null ? "development" : "v" + version;
    }

    private void showStartFailure(Throwable error) {
        log.error("The application could not start.", error);
        var cause = error;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        final var alert = new Alert(Alert.AlertType.ERROR, cause.toString());
        alert.setHeaderText("API Explorer could not start");
        alert.showAndWait();
        Platform.exit();
    }

}
