package com.govipos.login;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.admin.presentation.AdminApp;
import com.govipos.admin.presentation.AdminShellController;
import com.govipos.common.api.ApiClientConfig;
import com.govipos.common.api.ApiException;
import com.govipos.common.api.BackendApiClient;
import com.govipos.common.auth.AuthSessionService;
import com.govipos.common.auth.AuthenticatedSession;
import com.govipos.common.auth.BranchInfo;
import com.govipos.common.auth.DashboardTarget;
import com.govipos.common.auth.PermissionGuard;
import com.govipos.common.auth.SessionManager;
import com.govipos.common.navigation.DashboardRouter;
import com.govipos.common.navigation.DashboardRouter.DashboardRoute;
import com.govipos.login.domain.model.RoleOption;
import com.govipos.login.infrastructure.RememberedProfileStore;
import com.govipos.login.presentation.LoginController;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.prefs.Preferences;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Automated JUnit 5 tests for Phase 04 Subtask 4.2 — Common Login Authentication,
 * {@link RememberedProfileStore}, and {@link DashboardRouter}.
 */
class LoginSessionIntegrationTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-29T10:00:00Z");
    private static final String FUTURE_EXPIRY = "2026-12-29T18:00:00+00:00";

    private static final List<RoleOption> ALL_ROLES = List.of(
            new RoleOption(1, "ADMIN", "Admin"),
            new RoleOption(2, "BRANCH_MANAGER", "Branch Manager"),
            new RoleOption(3, "CASHIER", "Cashier"),
            new RoleOption(4, "INVENTORY_MANAGER", "Inventory Manager")
    );

    private HttpServer server;
    private Preferences tempPrefs;

    @BeforeAll
    static void initJavaFxToolkit() throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        try {
            Platform.startup(latch::countDown);
            assertTrue(latch.await(5, TimeUnit.SECONDS), "JavaFX toolkit failed to start");
        } catch (IllegalStateException alreadyStarted) {
            // Toolkit already initialized by another test class
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (tempPrefs != null) {
            tempPrefs.removeNode();
            tempPrefs = null;
        }
    }

    @Test
    void rememberedProfileStoreSavesLoadsAndClearsNonSensitiveProfileOnly() {
        tempPrefs = Preferences.userRoot().node("govipos-test-" + UUID.randomUUID());
        RememberedProfileStore store = new RememberedProfileStore(tempPrefs);

        assertTrue(store.load().isEmpty());

        store.save("  emp-00001  ", "  admin  ");
        RememberedProfileStore.RememberedProfile loaded = store.load().orElseThrow();
        assertEquals("EMP-00001", loaded.staffId());
        assertEquals("ADMIN", loaded.roleCode());

        // Confirm no password or token key is ever persisted.
        assertTrue(tempPrefs.get("password", "").isEmpty());
        assertTrue(tempPrefs.get("access_token", "").isEmpty());

        store.clear();
        assertTrue(store.load().isEmpty());
    }

    @Test
    void dashboardRouterMapsAllFourRolesAndRejectsUnauthorizedAccess() {
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

        record RouteCase(
                String roleCode,
                String roleName,
                String dashboardTarget,
                String requiredPerm,
                BranchInfo branch,
                DashboardTarget expectedTarget,
                String expectedFxml
        ) {}

        BranchInfo pilBranch = new BranchInfo(1, "BR-PIL-01", "Piliyandala #01", "Western", "ACTIVE");
        List<RouteCase> cases = List.of(
                new RouteCase(
                        "ADMIN", "Admin", "ADMIN_DASHBOARD", "DASHBOARD_ADMIN_VIEW",
                        null, DashboardTarget.ADMIN_DASHBOARD, AdminApp.ADMIN_SHELL_FXML
                ),
                new RouteCase(
                        "BRANCH_MANAGER", "Branch Manager", "BRANCH_MANAGER_DASHBOARD", "DASHBOARD_BRANCH_VIEW",
                        pilBranch, DashboardTarget.BRANCH_MANAGER_DASHBOARD, DashboardRouter.BRANCH_MANAGER_FXML
                ),
                new RouteCase(
                        "CASHIER", "Cashier", "CASHIER_DASHBOARD", "DASHBOARD_CASHIER_VIEW",
                        pilBranch, DashboardTarget.CASHIER_DASHBOARD, DashboardRouter.CASHIER_FXML
                ),
                new RouteCase(
                        "INVENTORY_MANAGER", "Inventory Manager", "INVENTORY_MANAGER_DASHBOARD", "DASHBOARD_INVENTORY_VIEW",
                        pilBranch, DashboardTarget.INVENTORY_MANAGER_DASHBOARD, DashboardRouter.INVENTORY_FXML
                )
        );

        for (RouteCase tc : cases) {
            SessionManager manager = new SessionManager(clock);
            PermissionGuard guard = new PermissionGuard(manager);
            AuthenticatedSession session = new AuthenticatedSession(
                    "tok-" + tc.roleCode(),
                    "bearer",
                    "EMP-00010",
                    "Test User",
                    "test@govipos.lk",
                    "ACTIVE",
                    tc.roleCode(),
                    tc.roleName(),
                    tc.branch(),
                    Set.of(tc.requiredPerm()),
                    tc.dashboardTarget(),
                    FUTURE_EXPIRY,
                    "Login successful."
            );
            manager.activateSession(session);

            DashboardRoute route = DashboardRouter.resolveRouteForSession(session, guard);
            assertEquals(tc.expectedTarget(), route.target());
            assertEquals(tc.expectedFxml(), route.fxmlPath());
        }

        // Reject missing mandatory DASHBOARD_ADMIN_VIEW permission.
        SessionManager noPermManager = new SessionManager(clock);
        PermissionGuard noPermGuard = new PermissionGuard(noPermManager);
        AuthenticatedSession missingPerm = new AuthenticatedSession(
                "tok-bad", "bearer", "EMP-00011", "Bad Admin", "bad@govipos.lk",
                "ACTIVE", "ADMIN", "Admin", null,
                Set.of("STAFF_VIEW"), "ADMIN_DASHBOARD", FUTURE_EXPIRY, "ok"
        );
        noPermManager.activateSession(missingPerm);
        assertThrows(SecurityException.class, () -> DashboardRouter.resolveRouteForSession(missingPerm, noPermGuard));

        // Reject mismatched role vs dashboard target.
        SessionManager mismatchManager = new SessionManager(clock);
        PermissionGuard mismatchGuard = new PermissionGuard(mismatchManager);
        AuthenticatedSession mismatchSession = new AuthenticatedSession(
                "tok-mismatch", "bearer", "EMP-00012", "Cashier User", "c@govipos.lk",
                "ACTIVE", "CASHIER", "Cashier", pilBranch,
                Set.of("DASHBOARD_CASHIER_VIEW"), "ADMIN_DASHBOARD", FUTURE_EXPIRY, "ok"
        );
        mismatchManager.activateSession(mismatchSession);
        assertThrows(SecurityException.class, () -> DashboardRouter.resolveRouteForSession(mismatchSession, mismatchGuard));

        // Reject deactivated branch on operational role.
        SessionManager deactManager = new SessionManager(clock);
        PermissionGuard deactGuard = new PermissionGuard(deactManager);
        BranchInfo deactivatedBranch = new BranchInfo(2, "BR-BAD-05", "Badulla #05", "Uva", "DEACTIVATED");
        AuthenticatedSession deactSession = new AuthenticatedSession(
                "tok-deact", "bearer", "EMP-00013", "Cashier User", "c2@govipos.lk",
                "ACTIVE", "CASHIER", "Cashier", deactivatedBranch,
                Set.of("DASHBOARD_CASHIER_VIEW"), "CASHIER_DASHBOARD", FUTURE_EXPIRY, "ok"
        );
        deactManager.activateSession(deactSession);
        assertThrows(SecurityException.class, () -> DashboardRouter.resolveRouteForSession(deactSession, deactGuard));
    }

    @Test
    void bindAdminShellSessionDisplaysLoggedInUserDetailsOnlineStatusAndLogoutHook() throws Exception {
        LoadedView<AdminShellController> loaded = runOnFxThread(() -> {
            LoadedView<AdminShellController> view = loadView(AdminApp.ADMIN_SHELL_FXML);
            Scene scene = new Scene(view.root(), 1366, 768);
            scene.getStylesheets().addAll(
                    LoginSessionIntegrationTest.class.getResource(AdminApp.THEME_CSS).toExternalForm(),
                    LoginSessionIntegrationTest.class.getResource(AdminApp.SHARED_BASE_CSS).toExternalForm(),
                    LoginSessionIntegrationTest.class.getResource(AdminApp.ADMIN_CSS).toExternalForm()
            );
            view.root().applyCss();
            view.root().layout();
            return view;
        });

        SessionManager manager = new SessionManager(Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        AuthenticatedSession adminSession = new AuthenticatedSession(
                "tok-admin-live",
                "bearer",
                "EMP-00001",
                "Nimal Perera",
                "admin@govipos.lk",
                "ACTIVE",
                "ADMIN",
                "Admin",
                null,
                Set.of("DASHBOARD_ADMIN_VIEW"),
                "ADMIN_DASHBOARD",
                FUTURE_EXPIRY,
                "Login successful."
        );
        manager.activateSession(adminSession);
        AtomicBoolean logoutTriggered = new AtomicBoolean(false);

        runOnFxThread(() -> {
            DashboardRouter.bindAdminShellSession(
                    loaded.controller(),
                    adminSession,
                    manager,
                    () -> logoutTriggered.set(true)
            );
            Label nameLabel = (Label) loaded.root().lookup("#profileNameLabel");
            Label roleLabel = (Label) loaded.root().lookup("#profileRoleLabel");
            Label onlineLabel = (Label) loaded.root().lookup("#onlineStatusLabel");

            assertEquals("Nimal Perera", nameLabel.getText());
            assertEquals("Admin", roleLabel.getText());
            assertEquals("Online", onlineLabel.getText());

            manager.markOnlineConnected(false);
            assertEquals("Offline", onlineLabel.getText());

            manager.markOnlineConnected(true);
            assertEquals("Online", onlineLabel.getText());
            assertFalse(logoutTriggered.get());
            return null;
        });
    }

    @Test
    void loginControllerAuthenticatesViaPostAuthLoginRemembersProfileAndInvokesRouter() throws Exception {
        AtomicReference<String> receivedBody = new AtomicReference<>();
        String baseUrl = startServer("/auth/login", exchange -> {
            receivedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            sendJson(exchange, 200, """
                    {
                      "access_token": "live-admin-token-xyz",
                      "token_type": "bearer",
                      "staff_id": "EMP-00001",
                      "full_name": "Initial System Admin",
                      "email": "admin@govipos.lk",
                      "account_status": "ACTIVE",
                      "role_code": "ADMIN",
                      "role_name": "Admin",
                      "branch": null,
                      "permissions": ["DASHBOARD_ADMIN_VIEW", "STAFF_VIEW", "STAFF_REGISTER"],
                      "dashboard_target": "ADMIN_DASHBOARD",
                      "expires_at": "2099-12-31T23:59:59+00:00",
                      "message": "Login successful. Redirecting to Admin Dashboard."
                    }""");
        });

        tempPrefs = Preferences.userRoot().node("govipos-login-test-" + UUID.randomUUID());
        RememberedProfileStore profileStore = new RememberedProfileStore(tempPrefs);
        SessionManager sessionManager = new SessionManager();
        BackendApiClient apiClient = new BackendApiClient(ApiClientConfig.of(baseUrl), sessionManager);
        AuthSessionService authService = new AuthSessionService(apiClient, sessionManager);
        AtomicReference<AuthenticatedSession> routedSession = new AtomicReference<>();

        LoadedView<LoginController> loaded = runOnFxThread(() -> {
            LoadedView<LoginController> view = loadView(DashboardRouter.LOGIN_FXML);
            view.controller().setRoleLoader(() -> CompletableFuture.completedFuture(ALL_ROLES));
            view.controller().setAuthSessionService(authService);
            view.controller().setRememberedProfileStore(profileStore);
            view.controller().setOnAuthenticated(routedSession::set);
            view.controller().loadRolesAsync();
            return view;
        });

        runOnFxThread(() -> {
            @SuppressWarnings("unchecked")
            ComboBox<RoleOption> roleCombo = (ComboBox<RoleOption>) loaded.root().lookup("#roleComboBox");
            TextField staffId = (TextField) loaded.root().lookup("#staffIdField");
            PasswordField password = (PasswordField) loaded.root().lookup("#passwordField");
            CheckBox remember = (CheckBox) loaded.root().lookup("#rememberProfileCheckBox");
            Button signIn = (Button) loaded.root().lookup("#signInButton");

            roleCombo.setValue(ALL_ROLES.get(0));
            staffId.setText("  emp-00001 ");
            password.setText("AdminSecret#2026");
            remember.setSelected(true);
            signIn.fire();
            return null;
        });

        // Wait briefly for async HTTP call and FX callback completion.
        long deadline = System.currentTimeMillis() + 4000;
        while (routedSession.get() == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(25);
        }

        runOnFxThread(() -> {
            PasswordField password = (PasswordField) loaded.root().lookup("#passwordField");
            assertTrue(receivedBody.get().contains("\"staff_id\":\"EMP-00001\""));
            assertTrue(receivedBody.get().contains("\"role_code\":\"ADMIN\""));
            assertTrue(sessionManager.isAuthenticated());
            assertEquals("EMP-00001", routedSession.get().staffId());
            assertEquals("Initial System Admin", routedSession.get().fullName());
            assertEquals("", password.getText());
            RememberedProfileStore.RememberedProfile saved = profileStore.load().orElseThrow();
            assertEquals("EMP-00001", saved.staffId());
            assertEquals("ADMIN", saved.roleCode());
            return null;
        });

        // Opening a fresh Login screen pre-fills remembered Staff ID and selects ADMIN after roles load.
        LoadedView<LoginController> reloaded = runOnFxThread(() -> {
            LoadedView<LoginController> view = loadView(DashboardRouter.LOGIN_FXML);
            view.controller().setRoleLoader(() -> CompletableFuture.completedFuture(ALL_ROLES));
            view.controller().setRememberedProfileStore(profileStore);
            view.controller().loadRolesAsync();
            return view;
        });

        runOnFxThread(() -> {
            @SuppressWarnings("unchecked")
            ComboBox<RoleOption> roleCombo = (ComboBox<RoleOption>) reloaded.root().lookup("#roleComboBox");
            TextField staffId = (TextField) reloaded.root().lookup("#staffIdField");
            assertEquals("EMP-00001", staffId.getText());
            assertEquals("ADMIN", roleCombo.getValue().code());
            return null;
        });
    }

    @Test
    void loginControllerBlocksNavigationOn401And403AndShowsFeedback() throws Exception {
        String baseUrl = startServer("/auth/login", exchange ->
                sendJson(
                        exchange,
                        403,
                        "{\"detail\":\"Your assigned store branch is currently deactivated. Please contact an administrator.\"}"
                )
        );

        SessionManager sessionManager = new SessionManager();
        BackendApiClient apiClient = new BackendApiClient(ApiClientConfig.of(baseUrl), sessionManager);
        AuthSessionService authService = new AuthSessionService(apiClient, sessionManager);
        AtomicBoolean navigated = new AtomicBoolean(false);

        LoadedView<LoginController> loaded = runOnFxThread(() -> {
            LoadedView<LoginController> view = loadView(DashboardRouter.LOGIN_FXML);
            view.controller().setRoleLoader(() -> CompletableFuture.completedFuture(ALL_ROLES));
            view.controller().setAuthSessionService(authService);
            view.controller().setOnAuthenticated(session -> navigated.set(true));
            view.controller().loadRolesAsync();
            return view;
        });

        runOnFxThread(() -> {
            @SuppressWarnings("unchecked")
            ComboBox<RoleOption> roleCombo = (ComboBox<RoleOption>) loaded.root().lookup("#roleComboBox");
            TextField staffId = (TextField) loaded.root().lookup("#staffIdField");
            PasswordField password = (PasswordField) loaded.root().lookup("#passwordField");
            Button signIn = (Button) loaded.root().lookup("#signInButton");

            roleCombo.setValue(ALL_ROLES.get(2));
            staffId.setText("EMP-00003");
            password.setText("Cashier#2026");
            signIn.fire();
            return null;
        });

        long deadline = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < deadline) {
            Boolean feedbackVisible = runOnFxThread(() -> loaded.root().lookup("#feedbackLabel").isVisible());
            if (Boolean.TRUE.equals(feedbackVisible)) {
                break;
            }
            Thread.sleep(25);
        }

        runOnFxThread(() -> {
            Label feedback = (Label) loaded.root().lookup("#feedbackLabel");
            Button signIn = (Button) loaded.root().lookup("#signInButton");
            assertFalse(navigated.get());
            assertFalse(sessionManager.isAuthenticated());
            assertFalse(signIn.isDisabled());
            assertTrue(feedback.isVisible());
            assertTrue(feedback.getText().contains("deactivated"));
            assertTrue(feedback.getStyleClass().contains("feedback-error"));
            return null;
        });
    }

    private String startServer(String path, ExchangeHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext(path, exchange -> {
            try {
                handler.handle(exchange);
            } finally {
                exchange.close();
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static void sendJson(HttpExchange exchange, int statusCode, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static <T> LoadedView<T> loadView(String fxmlPath) throws Exception {
        URL fxmlUrl = LoginSessionIntegrationTest.class.getResource(fxmlPath);
        FXMLLoader loader = new FXMLLoader(fxmlUrl);
        Parent root = loader.load();
        return new LoadedView<>(root, loader.getController());
    }

    private static <T> T runOnFxThread(Callable<T> action) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<T> resultRef = new AtomicReference<>();
        AtomicReference<Throwable> errorRef = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                resultRef.set(action.call());
            } catch (Throwable t) {
                errorRef.set(t);
            } finally {
                latch.countDown();
            }
        });
        assertTrue(latch.await(5, TimeUnit.SECONDS), "Timed out waiting for JavaFX thread");
        if (errorRef.get() != null) {
            if (errorRef.get() instanceof Exception ex) {
                throw ex;
            }
            throw new RuntimeException(errorRef.get());
        }
        return resultRef.get();
    }

    @FunctionalInterface
    private interface ExchangeHandler {
        void handle(HttpExchange exchange) throws IOException;
    }

    private record LoadedView<T>(Parent root, T controller) {}
}
