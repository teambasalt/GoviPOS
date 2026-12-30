package com.govipos.admin.domain.model;

/**
 * Staff account lifecycle statuses aligned with backend {@code app.models.auth.UserStatus}.
 */
public enum StaffStatus {
    ACTIVE("Active"),
    INACTIVE("Inactive"),
    SUSPENDED("Suspended");

    private final String displayLabel;

    StaffStatus(String displayLabel) {
        this.displayLabel = displayLabel;
    }

    public String displayLabel() {
        return displayLabel;
    }

    @Override
    public String toString() {
        return displayLabel;
    }
}
