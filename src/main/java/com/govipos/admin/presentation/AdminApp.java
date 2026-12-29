package com.govipos.admin.presentation;

import java.io.InputStream;
import java.net.URL;
import java.util.Objects;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.text.Font;
import javafx.stage.Stage;

/**
 * Standalone JavaFX Application entrypoint for previewing and running the GoviPOS Admin Dashboard UI.
 *
 * <p>Loads the shared GoviPOS stylesheets ({@code /Styles/theme.css} and {@code /Styles/inventory.css})
 * together with {@code /Styles/admin.css} so the Admin header, typography, radii, and cards match
 * teammates' dashboards identically.
 */
public class AdminApp {

    public static final String ADMIN_SHELL_FXML = "/com/govipos/admin/AdminShell.fxml";
    public static final String THEME_CSS = "/Styles/theme.css";
    public static final String SHARED_BASE_CSS = "/Styles/inventory.css";
    public static final String ADMIN_CSS = "/Styles/admin.css";

    private static final String[] BUNDLED_FONTS = {
            "/fonts/Inter-Bold.ttf",
            "/fonts/Manrope-Medium.ttf",
            "/fonts/Manrope-SemiBold.ttf",
            "/fonts/Manrope-Bold.ttf",
            "/fonts/SpaceGrotesk-Medium.ttf",
            "/fonts/SpaceGrotesk-Bold.ttf"
    };

    public static void main(String[] args) {
        Application.launch(FxApplication.class, args);
    }

    public static void loadBundledFonts() {
        for (String fontPath : BUNDLED_FONTS) {
            try (InputStream in = AdminApp.class.getResourceAsStream(fontPath)) {
                if (in != null) {
                    Font.loadFont(in, 12);
                }
            } catch (Exception ignored) {
                // Fall back gracefully to system sans-serif fonts
            }
        }
    }

    public static class FxApplication extends Application {

        @Override
        public void start(Stage primaryStage) throws Exception {
            loadBundledFonts();

            URL fxmlUrl = Objects.requireNonNull(
                    getClass().getResource(ADMIN_SHELL_FXML),
                    "Missing FXML resource: " + ADMIN_SHELL_FXML
            );
            FXMLLoader loader = new FXMLLoader(fxmlUrl);
            Parent root = loader.load();

            Scene scene = new Scene(root, 1366, 768);
            URL themeUrl = Objects.requireNonNull(
                    getClass().getResource(THEME_CSS),
                    "Missing CSS resource: " + THEME_CSS
            );
            URL sharedBaseUrl = Objects.requireNonNull(
                    getClass().getResource(SHARED_BASE_CSS),
                    "Missing CSS resource: " + SHARED_BASE_CSS
            );
            URL adminCssUrl = Objects.requireNonNull(
                    getClass().getResource(ADMIN_CSS),
                    "Missing CSS resource: " + ADMIN_CSS
            );
            scene.getStylesheets().addAll(
                    themeUrl.toExternalForm(),
                    sharedBaseUrl.toExternalForm(),
                    adminCssUrl.toExternalForm()
            );

            primaryStage.setTitle("GoviPOS - Admin Dashboard");
            primaryStage.setScene(scene);
            primaryStage.setMinWidth(1024);
            primaryStage.setMinHeight(640);
            primaryStage.show();
        }
    }
}
