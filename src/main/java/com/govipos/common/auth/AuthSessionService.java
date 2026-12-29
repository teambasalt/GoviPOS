package com.govipos.common.auth;

import com.govipos.common.api.BackendApiClient;
import com.govipos.login.domain.model.LoginRequest;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * UI-agnostic authentication and session lifecycle service shared across:
 * <ul>
 *   <li>Main Login screen ({@code LoginController})</li>
 *   <li>Role-based dashboard shells & Sign Out actions</li>
 *   <li>Online reconnection session verification ({@code GET /auth/me})</li>
 *   <li>Future Header Change Role (Quick Login) modal</li>
 * </ul>
 */
public class AuthSessionService {

    private final BackendApiClient apiClient;
    private final SessionManager sessionManager;
    private final PermissionGuard permissionGuard;

    public AuthSessionService(BackendApiClient apiClient) {
        this(apiClient, apiClient.getSessionManager());
    }

    public AuthSessionService(BackendApiClient apiClient, SessionManager sessionManager) {
        this(
                apiClient,
                sessionManager,
                new PermissionGuard(Objects.requireNonNull(sessionManager, "sessionManager must not be null"))
        );
    }

    public AuthSessionService(
            BackendApiClient apiClient,
            SessionManager sessionManager,
            PermissionGuard permissionGuard
    ) {
        this.apiClient = Objects.requireNonNull(apiClient, "apiClient must not be null");
        this.sessionManager = Objects.requireNonNull(sessionManager, "sessionManager must not be null");
        this.permissionGuard = Objects.requireNonNull(permissionGuard, "permissionGuard must not be null");
    }

    public SessionManager getSessionManager() {
        return sessionManager;
    }

    public PermissionGuard getPermissionGuard() {
        return permissionGuard;
    }

    /**
     * Validates {@link LoginRequest} inputs, calls {@code POST /auth/login}, verifies mandatory
     * 1-to-1 dashboard permissions, and activates the authenticated session in {@link SessionManager}.
     */
    public CompletableFuture<AuthenticatedSession> authenticateAndStartSessionAsync(LoginRequest request) {
        Objects.requireNonNull(request, "request must not be null");

        Optional<String> validationError = request.validate();
        if (validationError.isPresent()) {
            return CompletableFuture.failedFuture(new IllegalArgumentException(validationError.get()));
        }

        String staffId = request.normalizedStaffId();
        String roleCode = request.selectedRoleCode().orElse("");

        return apiClient.loginSessionAsync(staffId, request.password(), roleCode)
                .thenApply(session -> {
                    validateReturnedSession(session, roleCode);
                    sessionManager.activateSession(session);
                    DashboardTarget target = session.resolvedDashboardTarget()
                            .orElseThrow(() -> new SecurityException(
                                    "Unrecognized dashboard target returned by backend."
                            ));
                    permissionGuard.requireDashboardAccess(target);
                    return session;
                });
    }

    /**
     * Re-verifies the active Bearer token against {@code GET /auth/me} (e.g., after network
     * reconnection or before sensitive operations) and updates live profile/permissions.
     */
    public CompletableFuture<AuthenticatedSession> refreshCurrentSessionAsync() {
        Optional<AuthenticatedSession> existing = sessionManager.currentSession();
        if (existing.isEmpty() || sessionManager.activeAccessToken().isEmpty()) {
            return CompletableFuture.failedFuture(
                    new SecurityException("Authentication required. Please sign in.")
            );
        }

        return apiClient.fetchCurrentSessionAsync()
                .thenApply(refreshed -> {
                    AuthenticatedSession merged = sessionManager.updateAuthenticatedProfile(refreshed);
                    DashboardTarget target = merged.resolvedDashboardTarget()
                            .orElseThrow(() -> {
                                String msg = "Unrecognized dashboard target returned by backend.";
                                sessionManager.invalidateSession(msg);
                                return new SecurityException(msg);
                            });
                    permissionGuard.requireDashboardAccess(target);
                    return merged;
                });
    }

    /**
     * Revokes the current session on the server via {@code POST /auth/logout} and always clears
     * the local in-memory {@link SessionManager} afterwards.
     */
    public CompletableFuture<LogoutResult> logoutAsync() {
        if (sessionManager.activeAccessToken().isEmpty()) {
            sessionManager.clearSession();
            return CompletableFuture.completedFuture(new LogoutResult(true, "Signed out successfully."));
        }

        return apiClient.logoutSessionAsync()
                .whenComplete((result, error) -> sessionManager.clearSession());
    }

    private static void validateReturnedSession(AuthenticatedSession session, String expectedRoleCode) {
        if (session == null || !session.hasAccessToken()) {
            throw new SecurityException("Backend did not return a valid session token.");
        }
        if (!session.isActiveAccount()) {
            throw new SecurityException("Your staff account is not active.");
        }
        if (!expectedRoleCode.isBlank() && !expectedRoleCode.trim().equalsIgnoreCase(session.roleCode())) {
            throw new SecurityException(
                    "Selected role does not match the role verified by the server."
            );
        }
        if (!session.isBranchAcceptable()) {
            throw new SecurityException(
                    "Your assigned store branch is unavailable or deactivated."
            );
        }
        Optional<DashboardTarget> target = session.resolvedDashboardTarget();
        if (target.isEmpty() || !session.hasPermission(target.get().requiredPermission())) {
            throw new SecurityException(
                    "Your assigned role does not have permission to open its dashboard."
            );
        }
    }
}
