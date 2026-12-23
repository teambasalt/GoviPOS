package com.govipos.login.presentation;

import com.govipos.common.api.BackendApiClient; // Import the common API client to communicate with the FastAPI backend
import java.io.InputStream;
import java.net.URL;
import java.util.Objects;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.text.Font;
import javafx.stage.Stage;


public class LoginApp {

    private static final String LOGIN_FXML_PATH = "/com/govipos/login/LoginView.fxml";
    private static final String LOGIN_CSS_PATH = "/com/govipos/login/login.css";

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

    /**
     * Loads the team's bundled TTF fonts from {@code src/main/resources/fonts}.
     */
    public static void loadBundledFonts() {
        for (String fontPath : BUNDLED_FONTS) {
            try (InputStream in = LoginApp.class.getResourceAsStream(fontPath)) {
                if (in != null) {
                    Font.loadFont(in, 12);
                }
            } catch (Exception ignored) {
                // Gracefully fall back to system sans-serif fonts
            }
        }
    }

    /**
     * Inner JavaFX {@link Application} class bootstrapped by {@link LoginApp#main(String[])}.
     */
    public static class FxApplication extends Application {

        @Override
        public void start(Stage primaryStage) throws Exception {
            loadBundledFonts();

            URL fxmlUrl = Objects.requireNonNull(
                    getClass().getResource(LOGIN_FXML_PATH),
                    "Missing FXML resource: " + LOGIN_FXML_PATH
            );
            FXMLLoader loader = new FXMLLoader(fxmlUrl);
            Parent root = loader.load();

            // Get the login controller and configure backend health, role, and credential verification loaders
            LoginController controller = loader.getController();
            if (controller != null) {
                BackendApiClient apiClient = new BackendApiClient();
                controller.setHealthChecker(apiClient::checkHealthAsync);
                controller.setRoleLoader(apiClient::fetchRolesAsync);
                controller.setCredentialVerifier(apiClient::verifyCredentialsAsync);
            }

            Scene scene = new Scene(root, 1200, 720);
            URL cssUrl = Objects.requireNonNull(
                    getClass().getResource(LOGIN_CSS_PATH),
                    "Missing CSS resource: " + LOGIN_CSS_PATH
            );
            scene.getStylesheets().add(cssUrl.toExternalForm());

            primaryStage.setTitle("GoviPOS - Account Login");
            primaryStage.setScene(scene);
            primaryStage.setMinWidth(860);
            primaryStage.setMinHeight(560);
            primaryStage.show();

            // Verify backend connectivity and load roles asynchronously after displaying the login screen
            if (controller != null) {
                controller.verifyBackendConnectivityAsync();
                controller.loadRolesAsync();
            }
        }
    }
}
