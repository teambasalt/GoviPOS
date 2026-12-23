package com.govipos.login.domain.model;

/**
 * Staff roles supported by GoviPOS for role-based login and dashboard routing.
 *
 * <p>Display labels align with the existing role definitions used across the
 * Cashier, Inventory Manager, and Branch Manager modules.
 */
public enum StaffRole {
    ADMIN("Admin"),
    BRANCH_MANAGER("Branch Manager"),
    CASHIER("Cashier"),
    INVENTORY_MANAGER("Inventory Manager");

    private final String displayName;

    StaffRole(String displayName) {
        this.displayName = displayName;
    }

    /**
     * Returns the human-readable role label displayed in the UI dropdown.
     */
    public String getDisplayName() {
        return displayName;
    }

    /**
     * Returns the temporary role-based login success message before dashboard routing is wired.
     */
    public String redirectPreviewMessage() {
        return switch (this) {
            case ADMIN -> "Login successful. Redirecting to Admin Dashboard.";
            case BRANCH_MANAGER -> "Login successful. Redirecting to Branch Manager Dashboard.";
            case CASHIER -> "Login successful. Redirecting to Cashier Dashboard.";
            case INVENTORY_MANAGER -> "Login successful. Redirecting to Inventory Manager Dashboard.";
        };
    }

    @Override
    public String toString() {
        return displayName;
    }
}
