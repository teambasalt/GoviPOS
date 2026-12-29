package com.govipos.common.auth;

import java.util.Locale;
import java.util.Optional;

/**
 * Canonical 26 RBAC permission codes shared between the GoviPOS FastAPI backend
 * ({@code app.db.seed_permissions}) and the JavaFX desktop client.
 */
public enum PermissionCode {
    // --- Admin & Enterprise Governance (11) ---
    DASHBOARD_ADMIN_VIEW,
    STAFF_VIEW,
    STAFF_REGISTER,
    STAFF_ASSIGN_ROLE,
    BRANCH_VIEW_ALL,
    BRANCH_MANAGE,
    POS_TERMINAL_MANAGE,
    PERFORMANCE_ANALYSIS_VIEW,
    REPORT_VIEW_ALL,
    SYSTEM_MONITORING_VIEW,
    ALERT_VIEW_ALL,

    // --- Branch Manager Operations (6) ---
    DASHBOARD_BRANCH_VIEW,
    BRANCH_VIEW_OWN,
    SCHEME_MANAGE,
    SCHEME_VIEW_ACTIVE,
    REPORT_VIEW_BRANCH,
    ALERT_VIEW_BRANCH,

    // --- Cashier POS Operations (4) ---
    DASHBOARD_CASHIER_VIEW,
    POS_CHECKOUT_EXECUTE,
    CUSTOMER_CREDIT_MANAGE,
    REFUND_REQUEST_CREATE,

    // --- Inventory & Product Catalog Operations (5) ---
    DASHBOARD_INVENTORY_VIEW,
    CATALOG_VIEW,
    CATALOG_PRODUCT_CREATE,
    SUPPLIER_CREATE,
    INVENTORY_BATCH_MANAGE;

    /**
     * Parses a raw backend permission code safely without throwing on unknown future codes.
     */
    public static Optional<PermissionCode> fromCode(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(PermissionCode.valueOf(rawCode.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
