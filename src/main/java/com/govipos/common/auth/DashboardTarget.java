package com.govipos.common.auth;

import com.govipos.login.domain.model.StaffRole;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Mandatory 1-to-1 mapping between each GoviPOS staff role, its exclusive dashboard
 * permission, and its target JavaFX dashboard screen.
 *
 * <p>Reused across Main Login, Dashboard Navigation, and future Header Change Role (Quick Login)
 * to guarantee that no user can ever open a dashboard belonging to another role.
 */
public enum DashboardTarget {
    ADMIN_DASHBOARD(
            StaffRole.ADMIN,
            PermissionCode.DASHBOARD_ADMIN_VIEW,
            "Admin Dashboard"
    ),
    BRANCH_MANAGER_DASHBOARD(
            StaffRole.BRANCH_MANAGER,
            PermissionCode.DASHBOARD_BRANCH_VIEW,
            "Branch Manager Dashboard"
    ),
    CASHIER_DASHBOARD(
            StaffRole.CASHIER,
            PermissionCode.DASHBOARD_CASHIER_VIEW,
            "Cashier Dashboard"
    ),
    INVENTORY_MANAGER_DASHBOARD(
            StaffRole.INVENTORY_MANAGER,
            PermissionCode.DASHBOARD_INVENTORY_VIEW,
            "Inventory Manager Dashboard"
    );

    private final StaffRole staffRole;
    private final PermissionCode requiredPermission;
    private final String displayTitle;

    DashboardTarget(
            StaffRole staffRole,
            PermissionCode requiredPermission,
            String displayTitle
    ) {
        this.staffRole = Objects.requireNonNull(staffRole, "staffRole must not be null");
        this.requiredPermission = Objects.requireNonNull(
                requiredPermission,
                "requiredPermission must not be null"
        );
        this.displayTitle = Objects.requireNonNull(displayTitle, "displayTitle must not be null");
    }

    public StaffRole staffRole() {
        return staffRole;
    }

    public String roleCode() {
        return staffRole.name();
    }

    public PermissionCode requiredPermission() {
        return requiredPermission;
    }

    public String displayTitle() {
        return displayTitle;
    }

    /**
     * Resolves a {@link DashboardTarget} from the backend {@code dashboard_target} field.
     */
    public static Optional<DashboardTarget> fromTargetCode(String rawTargetCode) {
        if (rawTargetCode == null || rawTargetCode.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(DashboardTarget.valueOf(rawTargetCode.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    /**
     * Resolves the mandatory {@link DashboardTarget} for a database role code (e.g., {@code CASHIER}).
     */
    public static Optional<DashboardTarget> forRoleCode(String rawRoleCode) {
        if (rawRoleCode == null || rawRoleCode.isBlank()) {
            return Optional.empty();
        }
        String normalized = rawRoleCode.trim().toUpperCase(Locale.ROOT);
        for (DashboardTarget target : values()) {
            if (target.roleCode().equals(normalized)) {
                return Optional.of(target);
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves the mandatory {@link DashboardTarget} for a {@link StaffRole}.
     */
    public static DashboardTarget forStaffRole(StaffRole role) {
        Objects.requireNonNull(role, "role must not be null");
        return switch (role) {
            case ADMIN -> ADMIN_DASHBOARD;
            case BRANCH_MANAGER -> BRANCH_MANAGER_DASHBOARD;
            case CASHIER -> CASHIER_DASHBOARD;
            case INVENTORY_MANAGER -> INVENTORY_MANAGER_DASHBOARD;
        };
    }
}
