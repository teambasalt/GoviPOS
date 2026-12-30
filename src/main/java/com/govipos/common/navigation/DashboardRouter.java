package com.govipos.common.navigation;

import com.govipos.admin.presentation.AdminApp;
import com.govipos.admin.presentation.AdminShellController;
import com.govipos.cashier.infrastructure.persistence.DatabaseManager;
import com.govipos.cashier.presentation.CashierShellController;
import com.govipos.common.api.BackendApiClient;
import com.govipos.common.auth.AuthSessionService;
import com.govipos.common.auth.AuthenticatedSession;
import com.govipos.common.auth.DashboardTarget;
import com.govipos.common.auth.PermissionGuard;
import com.govipos.common.auth.SessionManager;
import com.govipos.inventory.presentation.InventoryShellController;
import com.govipos.login.infrastructure.RememberedProfileStore;
import com.govipos.login.presentation.LoginApp;
import com.govipos.login.presentation.LoginController;
import java.io.IOException;
import java.net.URL;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * Central JavaFX scene navigator enforcing mandatory 1-to-1 role-based dashboard routing
 * across all four GoviPOS staff roles and returning cleanly to Login on sign-out or session expiry.
 */
public class DashboardRouter {

    public static final String LOGIN_FXML = "/com/govipos/login/LoginView.fxml";
    public static final String LOGIN_CSS = "/com/govipos/login/login.css";

    public static final String BRANCH_MANAGER_FXML = "/com/govipos/branch/BranchManagerShell.fxml";
    public static final String CASHIER_FXML = "/com/govipos/cashier/shell/CashierShell.fxml";
    public static final String INVENTORY_FXML = "/com/govipos/inventory/shell/InventoryShell.fxml";

    public static final String THEME_CSS = "/Styles/theme.css";
    public static final String CASHIER_CSS = "/Styles/cashier.css";
    public static final String INVENTORY_CSS = "/Styles/inventory.css";

    private final Stage primaryStage;
    private final BackendApiClient apiClient;
    private final SessionManager sessionManager;
    private final PermissionGuard permissionGuard;
    private final AuthSessionService authSessionService;
    private final RememberedProfileStore rememberedProfileStore;

    private final Consumer<String> invalidationListener;
    private ChangeListener<Boolean> activeOnlineListener;

    /**
     * Resolved dashboard destination metadata for a verified {@link AuthenticatedSession}.
     */
    public record DashboardRoute(
            DashboardTarget target,
            String fxmlPath,
            List<String> stylesheets,
            String windowTitle,
            double width,
            double height
    ) {}

    public DashboardRouter(
            Stage primaryStage,
            BackendApiClient apiClient,
            SessionManager sessionManager,
            AuthSessionService authSessionService,
            RememberedProfileStore rememberedProfileStore
    ) {
        this.primaryStage = Objects.requireNonNull(primaryStage, "primaryStage must not be null");
        this.apiClient = Objects.requireNonNull(apiClient, "apiClient must not be null");
        this.sessionManager = Objects.requireNonNull(sessionManager, "sessionManager must not be null");
        this.authSessionService = Objects.requireNonNull(authSessionService, "authSessionService must not be null");
        this.permissionGuard = authSessionService.getPermissionGuard();
        this.rememberedProfileStore = Objects.requireNonNull(
                rememberedProfileStore,
                "rememberedProfileStore must not be null"
        );

        // Automatically return to LoginView if the active session expires or is revoked by the server.
        this.invalidationListener = reason -> Platform.runLater(() -> showLoginScreen(reason, true));
        this.sessionManager.addSessionInvalidatedListener(invalidationListener);
    }

    /**
     * Resolves and authorizes the exact 1-to-1 dashboard destination for {@code session}.
     *
     * @throws SecurityException if the session lacks its mandatory dashboard permission or role match
     */
    public static DashboardRoute resolveRouteForSession(
            AuthenticatedSession session,
            PermissionGuard guard
    ) {
        Objects.requireNonNull(session, "session must not be null");
        Objects.requireNonNull(guard, "guard must not be null");

        DashboardTarget target = session.resolvedDashboardTarget()
                .orElseThrow(() -> new SecurityException(
                        "Unable to determine an authorized dashboard for role: " + session.roleCode()
                ));

        // Enforce mandatory 1-to-1 role + DASHBOARD_*_VIEW permission check before routing.
        guard.requireDashboardAccess(target);

        String branchSuffix = session.branch() != null
                ? " (" + session.branchDisplayLabel() + ")"
                : "";

        return switch (target) {
            case ADMIN_DASHBOARD -> new DashboardRoute(
                    target,
                    AdminApp.ADMIN_SHELL_FXML,
                    List.of(AdminApp.THEME_CSS, AdminApp.SHARED_BASE_CSS, AdminApp.ADMIN_CSS),
                    "GoviPOS - Admin Dashboard",
                    1366,
                    768
            );
            case BRANCH_MANAGER_DASHBOARD -> new DashboardRoute(
                    target,
                    BRANCH_MANAGER_FXML,
                    List.of(),
                    "GoviPOS - Branch Manager Dashboard" + branchSuffix,
                    1280,
                    800
            );
            case CASHIER_DASHBOARD -> new DashboardRoute(
                    target,
                    CASHIER_FXML,
                    List.of(THEME_CSS, CASHIER_CSS),
                    "GoviPOS - Cashier Dashboard" + branchSuffix,
                    1280,
                    800
            );
            case INVENTORY_MANAGER_DASHBOARD -> new DashboardRoute(
                    target,
                    INVENTORY_FXML,
                    List.of(THEME_CSS, INVENTORY_CSS),
                    "GoviPOS - Inventory Manager Dashboard" + branchSuffix,
                    1366,
                    768
            );
        };
    }

    /**
     * Binds an authenticated Admin session's live user details, online status, and Sign Out action
     * into {@link AdminShellController}.
     */
    public static ChangeListener<Boolean> bindAdminShellSession(
            AdminShellController controller,
            AuthenticatedSession session,
            SessionManager sessionManager,
            Runnable onSignOut
    ) {
        Objects.requireNonNull(controller, "controller must not be null");
        Objects.requireNonNull(session, "session must not be null");
        Objects.requireNonNull(sessionManager, "sessionManager must not be null");

        String roleDisplay = (session.roleName() != null && !session.roleName().isBlank())
                ? session.roleName()
                : session.roleCode();
        controller.setAdminIdentity(session.fullName(), roleDisplay, session.staffId());
        controller.setOnlineStatus(sessionManager.isOnlineConnected());

        ChangeListener<Boolean> listener = (obs, oldVal, newVal) ->
                controller.setOnlineStatus(Boolean.TRUE.equals(newVal));
        sessionManager.onlineConnectedProperty().addListener(listener);

        if (onSignOut != null) {
            controller.setOnLogoutRequested(onSignOut);
        }
        return listener;
    }

    /**
     * Displays the shared GoviPOS Login screen and wires it to live PostgreSQL authentication.
     */
    public void showLoginScreen(String statusMessage, boolean isError) {
        detachOnlineListener();
        try {
            LoginApp.loadBundledFonts();
            FXMLLoader loader = createLoader(LOGIN_FXML);
            Parent root = loader.load();

            LoginController controller = loader.getController();
            if (controller != null) {
                controller.setHealthChecker(apiClient::checkHealthAsync);
                controller.setRoleLoader(apiClient::fetchRolesAsync);
                controller.setAuthSessionService(authSessionService);
                controller.setRememberedProfileStore(rememberedProfileStore);
                controller.setOnAuthenticated(this::openDashboardForSession);
                if (statusMessage != null && !statusMessage.isBlank()) {
                    controller.showStatusBanner(statusMessage, isError);
                }
            }

            Scene scene = new Scene(root, 1200, 720);
            addStylesheets(scene, List.of(LOGIN_CSS));

            primaryStage.setTitle("GoviPOS - Account Login");
            primaryStage.setScene(scene);
            primaryStage.setMinWidth(860);
            primaryStage.setMinHeight(560);
            if (!primaryStage.isShowing()) {
                primaryStage.show();
            }

            if (controller != null) {
                controller.verifyBackendConnectivityAsync();
                controller.loadRolesAsync();
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to load LoginView.fxml", ex);
        }
    }

    /**
     * Authorizes {@code session} and navigates the primary stage to its role's dashboard.
     */
    public void openDashboardForSession(AuthenticatedSession session) {
        DashboardRoute route = resolveRouteForSession(session, permissionGuard);
        detachOnlineListener();

        try {
            // Ensure local SQLite tables exist before opening Cashier or Branch Manager dashboards.
            if (route.target() == DashboardTarget.CASHIER_DASHBOARD
                    || route.target() == DashboardTarget.BRANCH_MANAGER_DASHBOARD) {
                new DatabaseManager().runMigrations();
            }

            LoginApp.loadBundledFonts();
            FXMLLoader loader = createLoader(route.fxmlPath());
            Parent root = loader.load();
            Object controller = loader.getController();

            bindControllerForRoute(route.target(), controller, session);

            Scene scene = new Scene(root, route.width(), route.height());
            addStylesheets(scene, route.stylesheets());

            primaryStage.setTitle(route.windowTitle());
            primaryStage.setScene(scene);
            primaryStage.setMinWidth(1024);
            primaryStage.setMinHeight(640);
            if (!primaryStage.isShowing()) {
                primaryStage.show();
            }
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to open dashboard: " + route.target(), ex);
        }
    }

    /**
     * Revokes the current session on the server and returns the user to LoginView.
     */
    public void handleLogout() {
        authSessionService.logoutAsync().whenComplete((result, error) -> Platform.runLater(() -> {
            String message = (result != null && !result.message().isBlank())
                    ? result.message()
                    : "Signed out successfully.";
            showLoginScreen(message, false);
        }));
    }

    private void bindControllerForRoute(
            DashboardTarget target,
            Object controller,
            AuthenticatedSession session
    ) {
        if (target == DashboardTarget.ADMIN_DASHBOARD && controller instanceof AdminShellController adminCtrl) {
            activeOnlineListener = bindAdminShellSession(
                    adminCtrl,
                    session,
                    sessionManager,
                    this::handleLogout
            );
            adminCtrl.configureBackendApiClient(apiClient);
            return;
        }

        if (target == DashboardTarget.CASHIER_DASHBOARD && controller instanceof CashierShellController cashierCtrl) {
            cashierCtrl.getSessionContext().setOnline(sessionManager.isOnlineConnected());
            activeOnlineListener = (obs, oldVal, newVal) ->
                    cashierCtrl.getSessionContext().setOnline(Boolean.TRUE.equals(newVal));
            sessionManager.onlineConnectedProperty().addListener(activeOnlineListener);
            return;
        }

        if (target == DashboardTarget.INVENTORY_MANAGER_DASHBOARD
                && controller instanceof InventoryShellController inventoryCtrl) {
            inventoryCtrl.getSessionContext().setOfficerName(session.fullName());
            inventoryCtrl.getSessionContext().setOfficerRole(
                    session.roleName().isBlank() ? session.roleCode() : session.roleName()
            );
            inventoryCtrl.getSessionContext().setBranchName(session.branchDisplayLabel());
        }
    }

    private void detachOnlineListener() {
        if (activeOnlineListener != null) {
            sessionManager.onlineConnectedProperty().removeListener(activeOnlineListener);
            activeOnlineListener = null;
        }
    }

    private FXMLLoader createLoader(String fxmlPath) {
        URL url = Objects.requireNonNull(
                getClass().getResource(fxmlPath),
                "Missing FXML resource: " + fxmlPath
        );
        return new FXMLLoader(url);
    }

    private void addStylesheets(Scene scene, List<String> stylesheetPaths) {
        for (String path : stylesheetPaths) {
            URL cssUrl = Objects.requireNonNull(
                    getClass().getResource(path),
                    "Missing CSS resource: " + path
            );
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }
    }
}
