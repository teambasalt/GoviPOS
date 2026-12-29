package com.govipos.common.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link PermissionCode}, {@link DashboardTarget}, {@link AuthenticatedSession},
 * {@link SessionManager}, and {@link PermissionGuard}.
 */
class PermissionGuardTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-29T10:00:00Z");
    private static final String FUTURE_EXPIRY = "2026-12-29T18:00:00+00:00";
    private static final String PAST_EXPIRY = "2026-12-29T09:59:59Z";

    private static BranchInfo activeBranch(int id, String code, String name) {
        return new BranchInfo(id, code, name, "Western", "ACTIVE");
    }

    private static AuthenticatedSession buildSession(
            String roleCode,
            String dashboardTarget,
            BranchInfo branch,
            Set<String> permissions,
            String accountStatus,
            String expiresAt
    ) {
        return new AuthenticatedSession(
                "secret-raw-bearer-token-12345",
                "bearer",
                "EMP-00010",
                "Kasinda Perera",
                "kasinda@govipos.lk",
                accountStatus,
                roleCode,
                roleCode,
                branch,
                permissions,
                dashboardTarget,
                expiresAt,
                "Login successful."
        );
    }

    @Test
    void permissionCodeContainsAllTwentySixCanonicalCodesAndParsesSafely() {
        assertEquals(26, PermissionCode.values().length);
        assertEquals(
                PermissionCode.STAFF_REGISTER,
                PermissionCode.fromCode("  staff_register  ").orElseThrow()
        );
        assertTrue(PermissionCode.fromCode("UNKNOWN_FUTURE_CODE").isEmpty());
        assertTrue(PermissionCode.fromCode(" ").isEmpty());
        assertTrue(PermissionCode.fromCode(null).isEmpty());
    }

    @Test
    void authenticatedSessionComputesInitialsBranchLabelsAndRedactsTokenInToString() {
        AuthenticatedSession adminSession = buildSession(
                "ADMIN",
                "ADMIN_DASHBOARD",
                null,
                Set.of("DASHBOARD_ADMIN_VIEW", "BRANCH_VIEW_ALL"),
                "ACTIVE",
                FUTURE_EXPIRY
        );

        assertEquals("KP", adminSession.initials());
        assertEquals("All Branches (Head Office)", adminSession.branchDisplayLabel());
        assertFalse(adminSession.toString().contains("secret-raw-bearer-token-12345"));

        AuthenticatedSession cashierSession = buildSession(
                "CASHIER",
                "CASHIER_DASHBOARD",
                activeBranch(1, "BR-PIL-01", "Piliyandala #01"),
                Set.of("DASHBOARD_CASHIER_VIEW"),
                "ACTIVE",
                FUTURE_EXPIRY
        );
        assertEquals("Piliyandala #01", cashierSession.branchDisplayLabel());
    }

    @Test
    void mandatoryOneToOneDashboardAccessAllowsOwnRoleAndBlocksAllCrossRoleDashboards() {
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

        record Case(String roleCode, DashboardTarget allowedTarget, BranchInfo branch, Set<String> perms) {}
        List<Case> cases = List.of(
                new Case(
                        "ADMIN",
                        DashboardTarget.ADMIN_DASHBOARD,
                        null,
                        Set.of("DASHBOARD_ADMIN_VIEW", "STAFF_REGISTER", "BRANCH_VIEW_ALL")
                ),
                new Case(
                        "BRANCH_MANAGER",
                        DashboardTarget.BRANCH_MANAGER_DASHBOARD,
                        activeBranch(1, "BR-PIL-01", "Piliyandala #01"),
                        Set.of("DASHBOARD_BRANCH_VIEW", "SCHEME_MANAGE")
                ),
                new Case(
                        "CASHIER",
                        DashboardTarget.CASHIER_DASHBOARD,
                        activeBranch(1, "BR-PIL-01", "Piliyandala #01"),
                        Set.of("DASHBOARD_CASHIER_VIEW", "POS_CHECKOUT_EXECUTE")
                ),
                new Case(
                        "INVENTORY_MANAGER",
                        DashboardTarget.INVENTORY_MANAGER_DASHBOARD,
                        activeBranch(2, "BR-DAM-02", "Dambulla #02"),
                        Set.of("DASHBOARD_INVENTORY_VIEW", "INVENTORY_BATCH_MANAGE")
                )
        );

        for (Case testCase : cases) {
            SessionManager manager = new SessionManager(clock);
            PermissionGuard guard = new PermissionGuard(manager);
            manager.activateSession(buildSession(
                    testCase.roleCode(),
                    testCase.allowedTarget().name(),
                    testCase.branch(),
                    testCase.perms(),
                    "ACTIVE",
                    FUTURE_EXPIRY
            ));

            assertTrue(guard.canAccessDashboard(testCase.allowedTarget()));
            assertNotNull(guard.requireDashboardAccess(testCase.allowedTarget()));

            for (DashboardTarget otherTarget : DashboardTarget.values()) {
                if (otherTarget != testCase.allowedTarget()) {
                    assertFalse(guard.canAccessDashboard(otherTarget));
                    assertThrows(
                            SecurityException.class,
                            () -> guard.requireDashboardAccess(otherTarget)
                    );
                }
            }
        }
    }

    @Test
    void expiredSessionTriggersInvalidationListenerAndBlocksPermissions() {
        SessionManager manager = new SessionManager(Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        PermissionGuard guard = new PermissionGuard(manager);
        List<String> reasons = new ArrayList<>();
        manager.addSessionInvalidatedListener(reasons::add);

        manager.activateSession(buildSession(
                "CASHIER",
                "CASHIER_DASHBOARD",
                activeBranch(1, "BR-PIL-01", "Piliyandala #01"),
                Set.of("DASHBOARD_CASHIER_VIEW", "POS_CHECKOUT_EXECUTE"),
                "ACTIVE",
                PAST_EXPIRY
        ));

        assertFalse(guard.hasPermission(PermissionCode.POS_CHECKOUT_EXECUTE));
        assertTrue(manager.currentSession().isEmpty());
        drainFxQueueIfRunning();
        assertEquals(1, reasons.size());
        assertTrue(reasons.get(0).toLowerCase().contains("expired"));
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

    @Test
    void enforcesGranularPermissionsAndBranchLevelIsolation() {
        SessionManager manager = new SessionManager(Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        PermissionGuard guard = new PermissionGuard(manager);

        // 1. Cashier at Branch #1 can access Branch #1, cannot access Branch #2, and cannot register staff.
        manager.activateSession(buildSession(
                "CASHIER",
                "CASHIER_DASHBOARD",
                activeBranch(1, "BR-PIL-01", "Piliyandala #01"),
                Set.of("DASHBOARD_CASHIER_VIEW", "POS_CHECKOUT_EXECUTE", "BRANCH_VIEW_OWN"),
                "ACTIVE",
                FUTURE_EXPIRY
        ));

        assertTrue(guard.hasPermission(PermissionCode.POS_CHECKOUT_EXECUTE));
        assertFalse(guard.hasPermission(PermissionCode.STAFF_REGISTER));
        assertThrows(
                SecurityException.class,
                () -> guard.requirePermission(PermissionCode.STAFF_REGISTER)
        );

        assertTrue(guard.canAccessBranch(1));
        assertFalse(guard.canAccessBranch(2));
        assertThrows(SecurityException.class, () -> guard.requireBranchAccess(2));
        assertEquals("BR-PIL-01", guard.currentBranchCodeOrDefault("FALLBACK"));

        // 2. Global Admin with BRANCH_VIEW_ALL can inspect all branches (including null).
        manager.activateSession(buildSession(
                "ADMIN",
                "ADMIN_DASHBOARD",
                null,
                Set.of("DASHBOARD_ADMIN_VIEW", "BRANCH_VIEW_ALL", "STAFF_REGISTER"),
                "ACTIVE",
                FUTURE_EXPIRY
        ));

        assertTrue(guard.canAccessBranch(null));
        assertTrue(guard.canAccessBranch(1));
        assertTrue(guard.canAccessBranch(2));
        assertEquals("GLOBAL", guard.currentBranchCodeOrDefault("GLOBAL"));
    }
}
