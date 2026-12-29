package com.govipos.common.auth;

import java.util.Objects;
import java.util.Optional;

/**
 * Reusable frontend RBAC, mandatory dashboard-routing, and branch-scope authorization guard.
 *
 * <p>Works alongside FastAPI's {@code auth_deps.py} so UI screens hide or block unauthorized
 * dashboards, actions, and cross-branch views before requests are even sent, while the backend
 * remains the authoritative security gate.
 */
public class PermissionGuard {

    private final SessionManager sessionManager;

    public PermissionGuard() {
        this(SessionManager.getInstance());
    }

    public PermissionGuard(SessionManager sessionManager) {
        this.sessionManager = Objects.requireNonNull(sessionManager, "sessionManager must not be null");
    }

    /**
     * Verifies and returns an active, non-expired session with acceptable account and branch status.
     *
     * @throws SecurityException if no valid session exists or if the session has expired/been deactivated
     */
    public AuthenticatedSession requireAuthenticatedSession() {
        Optional<AuthenticatedSession> candidate = sessionManager.currentSession();
        if (candidate.isEmpty() || !candidate.get().hasAccessToken()) {
            throw new SecurityException("Authentication required. Please sign in.");
        }

        AuthenticatedSession session = candidate.get();
        if (session.isExpired(sessionManager.now())) {
            String message = "Your session has expired. Please sign in again.";
            sessionManager.invalidateSession(message);
            throw new SecurityException(message);
        }
        if (!session.isActiveAccount()) {
            String message = "Your staff account is not active. Please contact an administrator.";
            sessionManager.invalidateSession(message);
            throw new SecurityException(message);
        }
        if (!session.isBranchAcceptable()) {
            String message = "Your assigned store branch is unavailable or deactivated.";
            sessionManager.invalidateSession(message);
            throw new SecurityException(message);
        }
        return session;
    }

    /**
     * Returns {@code true} if the current user holds {@code permission}.
     */
    public boolean hasPermission(PermissionCode permission) {
        if (permission == null) {
            return false;
        }
        try {
            AuthenticatedSession session = requireAuthenticatedSession();
            return session.hasPermission(permission);
        } catch (SecurityException ex) {
            return false;
        }
    }

    /**
     * Returns {@code true} if the current user holds every specified permission.
     */
    public boolean hasAllPermissions(PermissionCode... permissions) {
        if (permissions == null || permissions.length == 0) {
            return false;
        }
        try {
            AuthenticatedSession session = requireAuthenticatedSession();
            for (PermissionCode permission : permissions) {
                if (permission == null || !session.hasPermission(permission)) {
                    return false;
                }
            }
            return true;
        } catch (SecurityException ex) {
            return false;
        }
    }

    /**
     * Enforces that the current user holds {@code permission}, throwing {@link SecurityException} otherwise.
     */
    public AuthenticatedSession requirePermission(PermissionCode permission) {
        Objects.requireNonNull(permission, "permission must not be null");
        AuthenticatedSession session = requireAuthenticatedSession();
        if (!session.hasPermission(permission)) {
            throw new SecurityException("You do not have permission to perform this action.");
        }
        return session;
    }

    /**
     * Enforces that the current user holds all {@code requiredPermissions}.
     */
    public AuthenticatedSession requireAllPermissions(PermissionCode... requiredPermissions) {
        Objects.requireNonNull(requiredPermissions, "requiredPermissions must not be null");
        if (requiredPermissions.length == 0) {
            throw new IllegalArgumentException("At least one permission is required.");
        }
        AuthenticatedSession session = requireAuthenticatedSession();
        for (PermissionCode permission : requiredPermissions) {
            Objects.requireNonNull(permission, "permission item must not be null");
            if (!session.hasPermission(permission)) {
                throw new SecurityException("You do not have permission to perform this action.");
            }
        }
        return session;
    }

    /**
     * Returns {@code true} strictly when the active user's role, dashboard target, and
     * mandatory {@code DASHBOARD_*_VIEW} permission match {@code target}.
     */
    public boolean canAccessDashboard(DashboardTarget target) {
        if (target == null) {
            return false;
        }
        try {
            requireDashboardAccess(target);
            return true;
        } catch (SecurityException ex) {
            return false;
        }
    }

    /**
     * Enforces mandatory 1-to-1 role-based dashboard access and prevents cross-role dashboard entry.
     */
    public AuthenticatedSession requireDashboardAccess(DashboardTarget target) {
        Objects.requireNonNull(target, "target must not be null");
        AuthenticatedSession session = requireAuthenticatedSession();

        if (!target.roleCode().equalsIgnoreCase(session.roleCode())) {
            throw new SecurityException(
                    "Access denied: your assigned role cannot open the " + target.displayTitle() + "."
            );
        }
        if (!session.dashboardTarget().isEmpty()
                && !target.name().equalsIgnoreCase(session.dashboardTarget())) {
            throw new SecurityException(
                    "Access denied: dashboard target mismatch for " + target.displayTitle() + "."
            );
        }
        if (!session.hasPermission(target.requiredPermission())) {
            throw new SecurityException(
                    "Access denied: missing required permission " + target.requiredPermission().name() + "."
            );
        }
        return session;
    }

    /**
     * Returns {@code true} if the current user is allowed to access data for {@code targetBranchId}.
     * Global roles with {@link PermissionCode#BRANCH_VIEW_ALL} can view all branches; operational
     * roles are restricted strictly to their assigned store branch ID.
     */
    public boolean canAccessBranch(Integer targetBranchId) {
        try {
            requireBranchAccess(targetBranchId);
            return true;
        } catch (SecurityException ex) {
            return false;
        }
    }

    /**
     * Enforces branch-level data isolation on the client.
     */
    public AuthenticatedSession requireBranchAccess(Integer targetBranchId) {
        AuthenticatedSession session = requireAuthenticatedSession();
        if (session.hasPermission(PermissionCode.BRANCH_VIEW_ALL)) {
            return session;
        }
        BranchInfo assignedBranch = session.branch();
        if (assignedBranch == null || !assignedBranch.isActive()) {
            throw new SecurityException("No active store branch is assigned to your staff account.");
        }
        if (targetBranchId != null && assignedBranch.id() != targetBranchId) {
            throw new SecurityException(
                    "Access denied: you can only access data for your assigned store branch."
            );
        }
        return session;
    }

    /**
     * Returns the authenticated user's {@code branch_code} if assigned, or {@code fallbackBranchCode}
     * (useful when tagging local POS/SQLite transactions without breaking standalone tests).
     */
    public String currentBranchCodeOrDefault(String fallbackBranchCode) {
        return sessionManager.currentSession()
                .map(AuthenticatedSession::branch)
                .filter(Objects::nonNull)
                .map(BranchInfo::branchCode)
                .filter(code -> !code.isBlank())
                .orElse(fallbackBranchCode);
    }
}
