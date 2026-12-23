package com.govipos.login.domain.model;

import java.util.Optional;
import java.util.OptionalInt;

/**
 * Immutable data transfer record representing a staff login form submission.
 *
 * <p>Captures both the dynamically loaded {@link RoleOption} (database {@code id},
 * {@code code}, and {@code name}) for future backend authentication and the matching
 * {@link StaffRole} enum constant when available.
 *
 * @param selectedRole    dynamically loaded database role option selected in the dropdown
 * @param role            matching GoviPOS staff role enum (if mapped)
 * @param staffId         trimmed staff identifier (e.g., {@code EMP-84021})
 * @param password        entered staff password (never logged in plain text)
 * @param rememberProfile whether the user opted to remember this staff profile locally
 */
public record LoginRequest(
        RoleOption selectedRole,
        StaffRole role,
        String staffId,
        String password,
        boolean rememberProfile
) {

    /**
     * Creates a login request from a dynamically loaded {@link RoleOption}.
     */
    public static LoginRequest forSelectedRole(
            RoleOption selectedRole,
            String staffId,
            String password,
            boolean rememberProfile
    ) {
        return new LoginRequest(
                selectedRole,
                selectedRole == null ? null : selectedRole.toStaffRole().orElse(null),
                staffId,
                password,
                rememberProfile
        );
    }

    /**
     * Backward-compatible constructor accepting a {@link StaffRole} enum directly.
     */
    public LoginRequest(
            StaffRole role,
            String staffId,
            String password,
            boolean rememberProfile
    ) {
        this(null, role, staffId, password, rememberProfile);
    }

    /**
     * Validates that an assigned staff role has been selected.
     */
    public Optional<String> validateRoleSelection() {
        // Require a selected role before checking Staff ID and password.
        if (selectedRole == null && role == null) {
            return Optional.of("Please select your assigned staff role.");
        }
        return Optional.empty();
    }

    /**
     * Validates that all required login fields (role, Staff ID, and password) are provided.
     *
     * @return an {@link Optional} containing a user-facing validation message if invalid,
     *         or {@link Optional#empty()} when all fields are valid
     */
    public Optional<String> validate() {
        Optional<String> roleError = validateRoleSelection();
        if (roleError.isPresent()) {
            return roleError;
        }
        if (staffId == null || staffId.trim().isEmpty()) {
            return Optional.of("Please enter your Staff ID.");
        }
        if (password == null || password.isEmpty()) {
            return Optional.of("Please enter your password.");
        }
        return Optional.empty();
    }

    /**
     * Returns the database role ID when a dynamic {@link RoleOption} was selected.
     */
    public OptionalInt selectedRoleId() {
        return selectedRole == null ? OptionalInt.empty() : OptionalInt.of(selectedRole.id());
    }

    /**
     * Returns the role code (e.g., {@code ADMIN}, {@code CASHIER}) for authentication.
     */
    public Optional<String> selectedRoleCode() {
        if (selectedRole != null) {
            return Optional.of(selectedRole.code());
        }
        return role == null ? Optional.empty() : Optional.of(role.name());
    }

    /**
     * Returns the human-readable display name of the selected role.
     */
    public String roleDisplayName() {
        if (selectedRole != null) {
            return selectedRole.name();
        }
        return role == null ? "" : role.getDisplayName();
    }

    /**
     * Returns the Staff ID normalized with leading and trailing whitespace removed.
     */
    public String normalizedStaffId() {
        return staffId == null ? "" : staffId.trim();
    }
}
