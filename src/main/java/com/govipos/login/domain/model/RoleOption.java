package com.govipos.login.domain.model;

import java.util.Locale;
import java.util.Optional;

/**
 * Immutable staff role record loaded dynamically from PostgreSQL via {@code GET /auth/roles}.
 *
 * <p>Stores the database primary key ({@code id}), stable role {@code code} (for future
 * authentication and authorization), and human-readable {@code name} displayed in the UI.
 *
 * @param id   database role ID
 * @param code unique uppercase role code (e.g., {@code ADMIN}, {@code CASHIER})
 * @param name display label shown in the role selector dropdown
 */
public record RoleOption(int id, String code, String name) {

    public RoleOption {
        if (id <= 0) {
            throw new IllegalArgumentException("Role id must be positive.");
        }
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Role code must not be blank.");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Role name must not be blank.");
        }
        code = code.trim();
        name = name.trim();// Normalize whitespace so role codes and display labels stay clean.
    }

    /**
     * Maps this role's {@code code} to a known {@link StaffRole} enum constant if present.
     */
    public Optional<StaffRole> toStaffRole() {
        try {
            return Optional.of(StaffRole.valueOf(code.toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    @Override
    public String toString() {  // Display the human-readable role name by default in JavaFX UI controls.
        return name;
    }
}
