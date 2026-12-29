package com.govipos.login.presentation;

import com.govipos.common.api.BackendApiClient;
import com.govipos.common.auth.AuthSessionService;
import com.govipos.common.auth.SessionManager;
import com.govipos.common.navigation.DashboardRouter;
import com.govipos.login.infrastructure.RememberedProfileStore;
import java.io.InputStream;
import javafx.application.Application;
import javafx.scene.text.Font;
import javafx.stage.Stage;

/**
 * Main GoviPOS JavaFX Application entrypoint starting on the unified Staff Login screen
 * and routing authenticated users strictly to their role-authorized dashboard.
 */
public class LoginApp {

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
        public void start(Stage primaryStage) {
            SessionManager sessionManager = SessionManager.getInstance();
            BackendApiClient apiClient = new BackendApiClient();
            AuthSessionService authSessionService = new AuthSessionService(apiClient, sessionManager);
            RememberedProfileStore rememberedProfileStore = new RememberedProfileStore();

            DashboardRouter router = new DashboardRouter(
                    primaryStage,
                    apiClient,
                    sessionManager,
                    authSessionService,
                    rememberedProfileStore
            );
            router.showLoginScreen(null, false);
        }
    }
}
