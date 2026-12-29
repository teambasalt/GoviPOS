package com.govipos.common.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.common.api.ApiClientConfig;
import com.govipos.common.api.ApiException;
import com.govipos.common.api.BackendApiClient;
import com.govipos.login.domain.model.LoginRequest;
import com.govipos.login.domain.model.RoleOption;
import com.govipos.login.domain.model.StaffRole;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Integration tests for {@link AuthSessionService}, {@link SessionManager}, and
 * {@link BackendApiClient} Bearer session handling against an embedded local HTTP server.
 */
class AuthSessionServiceTest {

    private HttpServer server;

    private record SimpleAck(boolean ok) {}

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    @Test
    void loginRefreshProtectedCallAndLogoutLifecycleWorksEndToEnd() throws IOException {
        AtomicReference<String> meAuthHeader = new AtomicReference<>();
        AtomicReference<String> patchAuthHeader = new AtomicReference<>();
        AtomicReference<String> logoutAuthHeader = new AtomicReference<>();
        AtomicReference<String> loginAuthHeader = new AtomicReference<>();

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());

        server.createContext("/auth/login", exchange -> {
            try {
                loginAuthHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
                sendJson(exchange, 200, """
                        {
                          "access_token": "tok-admin-abc123",
                          "token_type": "bearer",
                          "staff_id": "EMP-00001",
                          "full_name": "GoviPOS System Admin",
                          "email": "admin@govipos.lk",
                          "account_status": "ACTIVE",
                          "role_code": "ADMIN",
                          "role_name": "Admin",
                          "branch": null,
                          "permissions": ["DASHBOARD_ADMIN_VIEW", "STAFF_REGISTER", "STAFF_ASSIGN_ROLE"],
                          "dashboard_target": "ADMIN_DASHBOARD",
                          "expires_at": "2099-12-31T23:59:59+00:00",
                          "message": "Login successful. Redirecting to Admin Dashboard."
                        }""");
            } finally {
                exchange.close();
            }
        });

        server.createContext("/auth/me", exchange -> {
            try {
                meAuthHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
                sendJson(exchange, 200, """
                        {
                          "staff_id": "EMP-00001",
                          "full_name": "GoviPOS System Admin",
                          "email": "admin@govipos.lk",
                          "account_status": "ACTIVE",
                          "role_code": "ADMIN",
                          "role_name": "Admin",
                          "branch": null,
                          "permissions": ["DASHBOARD_ADMIN_VIEW", "STAFF_REGISTER", "STAFF_ASSIGN_ROLE", "BRANCH_VIEW_ALL"],
                          "dashboard_target": "ADMIN_DASHBOARD",
                          "expires_at": "2099-12-31T23:59:59+00:00"
                        }""");
            } finally {
                exchange.close();
            }
        });

        server.createContext("/admin/staff/EMP-00002/assignment", exchange -> {
            try {
                assertEquals("PATCH", exchange.getRequestMethod());
                patchAuthHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
                sendJson(exchange, 200, "{\"ok\":true}");
            } finally {
                exchange.close();
            }
        });

        server.createContext("/auth/logout", exchange -> {
            try {
                logoutAuthHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
                sendJson(exchange, 200, "{\"logged_out\":true,\"message\":\"Signed out successfully.\"}");
            } finally {
                exchange.close();
            }
        });

        server.start();
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

        SessionManager sessionManager = new SessionManager();
        BackendApiClient client = new BackendApiClient(ApiClientConfig.of(baseUrl), sessionManager);
        AuthSessionService authService = new AuthSessionService(client, sessionManager);

        LoginRequest request = LoginRequest.forSelectedRole(
                new RoleOption(1, "ADMIN", "Admin"),
                "  emp-00001 ",
                "Admin#2026!",
                false
        );

        // 1. Authenticate and activate session.
        AuthenticatedSession loggedIn = authService.authenticateAndStartSessionAsync(request).join();
        assertNull(loginAuthHeader.get());
        assertTrue(sessionManager.isAuthenticated());
        assertEquals("EMP-00001", loggedIn.staffId());
        assertEquals(DashboardTarget.ADMIN_DASHBOARD, loggedIn.resolvedDashboardTarget().orElseThrow());

        // 2. Refresh session via GET /auth/me (preserves active Bearer token and updates permissions).
        AuthenticatedSession refreshed = authService.refreshCurrentSessionAsync().join();
        assertEquals("Bearer tok-admin-abc123", meAuthHeader.get());
        assertEquals("tok-admin-abc123", refreshed.accessToken());
        assertTrue(refreshed.hasPermission(PermissionCode.BRANCH_VIEW_ALL));

        // 3. Protected PATCH request automatically attaches Authorization: Bearer <token>.
        SimpleAck ack = client.patchAsync(
                "/admin/staff/EMP-00002/assignment",
                Map.of("role_code", "CASHIER"),
                SimpleAck.class
        ).join();
        assertTrue(ack.ok());
        assertEquals("Bearer tok-admin-abc123", patchAuthHeader.get());

        // 4. Logout revokes server session and clears local SessionManager.
        LogoutResult logout = authService.logoutAsync().join();
        assertTrue(logout.loggedOut());
        assertEquals("Bearer tok-admin-abc123", logoutAuthHeader.get());
        assertFalse(sessionManager.isAuthenticated());
        assertTrue(sessionManager.currentSession().isEmpty());
    }

    @Test
    void invalidLoginFormFailsFastWithoutCallingBackend() {
        SessionManager sessionManager = new SessionManager();
        BackendApiClient client = new BackendApiClient(
                ApiClientConfig.of("http://127.0.0.1:9"),
                sessionManager
        );
        AuthSessionService authService = new AuthSessionService(client, sessionManager);

        LoginRequest badRequest = new LoginRequest(StaffRole.CASHIER, "INVALID-ID", "secret", false);
        CompletionException thrown = assertThrows(
                CompletionException.class,
                () -> authService.authenticateAndStartSessionAsync(badRequest).join()
        );
        assertInstanceOf(IllegalArgumentException.class, thrown.getCause());
        assertFalse(sessionManager.isAuthenticated());
    }

    @Test
    void revokesLocalSessionOn401AndRoleChanged403ButKeepsSessionOnActionPermission403AndNetworkDrop()
            throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());

        server.createContext("/forbidden-action", exchange -> {
            try {
                sendJson(exchange, 403, "{\"detail\":\"You do not have permission to perform this action.\"}");
            } finally {
                exchange.close();
            }
        });

        server.createContext("/role-revoked", exchange -> {
            try {
                sendJson(
                        exchange,
                        403,
                        "{\"detail\":\"Your assigned role has changed or been revoked. Please sign in again.\"}"
                );
            } finally {
                exchange.close();
            }
        });

        server.createContext("/session-expired", exchange -> {
            try {
                sendJson(exchange, 401, "{\"detail\":\"Your session has expired. Please sign in again.\"}");
            } finally {
                exchange.close();
            }
        });

        server.start();
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

        SessionManager sessionManager = new SessionManager();
        List<String> invalidationReasons = new ArrayList<>();
        sessionManager.addSessionInvalidatedListener(invalidationReasons::add);

        BackendApiClient client = new BackendApiClient(ApiClientConfig.of(baseUrl), sessionManager);

        AuthenticatedSession cashierSession = new AuthenticatedSession(
                "tok-cashier-001",
                "bearer",
                "EMP-00003",
                "Priyantha Kumara",
                "priyantha@govipos.lk",
                "ACTIVE",
                "CASHIER",
                "Cashier",
                new BranchInfo(1, "BR-PIL-01", "Piliyandala #01", "Western", "ACTIVE"),
                java.util.Set.of("DASHBOARD_CASHIER_VIEW", "POS_CHECKOUT_EXECUTE"),
                "CASHIER_DASHBOARD",
                "2099-12-31T23:59:59Z",
                "Login successful."
        );
        sessionManager.activateSession(cashierSession);

        // 1. Normal action-level 403 must NOT destroy the user's active session.
        CompletionException actionDenied = assertThrows(
                CompletionException.class,
                () -> client.getAsync("/forbidden-action", SimpleAck.class).join()
        );
        assertEquals(403, assertInstanceOf(ApiException.class, actionDenied.getCause()).getStatusCode());
        assertTrue(sessionManager.isAuthenticated());
        assertTrue(invalidationReasons.isEmpty());

        // 2. Transient network drop marks onlineConnected=false WITHOUT wiping the active session.
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        BackendApiClient offlineClient = new BackendApiClient(
                ApiClientConfig.of("http://127.0.0.1:" + closedPort, Duration.ofSeconds(1), Duration.ofSeconds(1)),
                sessionManager
        );
        assertThrows(
                CompletionException.class,
                () -> offlineClient.getAsync("/auth/me", AuthenticatedSession.class).join()
        );
        assertFalse(sessionManager.isOnlineConnected());
        assertTrue(sessionManager.isAuthenticated());
        assertNotNull(sessionManager.currentSession().orElse(null));

        // 3. Role-changed 403 invalidates the local session immediately and restores onlineConnected=true.
        assertThrows(
                CompletionException.class,
                () -> client.getAsync("/role-revoked", SimpleAck.class).join()
        );
        assertTrue(sessionManager.isOnlineConnected());
        assertFalse(sessionManager.isAuthenticated());
        drainFxQueueIfRunning();
        assertEquals(1, invalidationReasons.size());
        assertTrue(invalidationReasons.get(0).contains("assigned role has changed"));

        // 4. Expired 401 also invalidates an active session immediately.
        sessionManager.activateSession(cashierSession);
        assertThrows(
                CompletionException.class,
                () -> client.getAsync("/session-expired", SimpleAck.class).join()
        );
        assertFalse(sessionManager.isAuthenticated());
        drainFxQueueIfRunning();
        assertEquals(2, invalidationReasons.size());
    }

    private static void drainFxQueueIfRunning() {
        CountDownLatch latch = new CountDownLatch(1);
        try {
            Platform.runLater(latch::countDown);
            latch.await(2, TimeUnit.SECONDS);
        } catch (IllegalStateException | InterruptedException ignored) {
            // Toolkit not initialized when running standalone without JavaFX UI tests
        }
    }

    private static void sendJson(HttpExchange exchange, int statusCode, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
