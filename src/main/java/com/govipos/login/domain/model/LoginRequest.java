package com.govipos.login.domain.model;

import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Pattern;

/**
 * Immutable data transfer record representing a staff login form submission.
 *
 * <p>Captures both the dynamically loaded {@link RoleOption} (database {@code id},
 * {@code code}, and {@code name}) for future backend authentication and the matching
 * {@link StaffRole} enum constant when available.
 *
 * @param selectedRole    dynamically loaded database role option selected in the dropdown
 * @param role            matching GoviPOS staff role enum (if mapped)
 * @param staffId         staff identifier (normalized to uppercase, e.g., {@code EMP-84021})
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

    /** Maximum Staff ID length matching {@code user_accounts.staff_id VARCHAR(50)}. */
    public static final int MAX_STAFF_ID_LENGTH = 50;

    private static final Pattern INTERNAL_WHITESPACE_PATTERN = Pattern.compile("\\s");
    private static final Pattern STAFF_ID_PATTERN = Pattern.compile("^EMP-\\d{5}$");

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
     * Validates the Staff ID input for empty values, internal whitespace, maximum length,
     * and the canonical GoviPOS format ({@code EMP-12345}).
     *
     * @return an {@link Optional} containing a user-facing validation message if invalid,
     *         or {@link Optional#empty()} when the Staff ID is valid
     */
    public Optional<String> validateStaffId() {
        if (staffId == null) {
            return Optional.of("Please enter your Staff ID.");
        }

        String trimmed = staffId.trim();
        if (trimmed.isEmpty()) {
            return Optional.of("Please enter your Staff ID.");
        }

        if (INTERNAL_WHITESPACE_PATTERN.matcher(trimmed).find()) {
            return Optional.of("Staff ID cannot contain spaces.");
        }

        if (trimmed.length() > MAX_STAFF_ID_LENGTH) {
            return Optional.of("Staff ID must be 50 characters or fewer.");
        }

        String normalized = trimmed.toUpperCase(Locale.ROOT);
        if (!STAFF_ID_PATTERN.matcher(normalized).matches()) {
            return Optional.of("Staff ID must follow the format EMP-12345.");
        }

        return Optional.empty();
    }

    /**
     * Validates that all required login fields (role, Staff ID, and password) are provided
     * and conform to expected input rules.
     *
     * @return an {@link Optional} containing a user-facing validation message if invalid,
     *         or {@link Optional#empty()} when all fields are valid
     */
    public Optional<String> validate() {
        Optional<String> roleError = validateRoleSelection();
        if (roleError.isPresent()) {
            return roleError;
        }
        Optional<String> staffIdError = validateStaffId();
        if (staffIdError.isPresent()) {
            return staffIdError;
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
     * Returns the Staff ID normalized by trimming surrounding whitespace and converting
     * to uppercase using {@link Locale#ROOT}.
     */
    public String normalizedStaffId() {
        return staffId == null ? "" : staffId.trim().toUpperCase(Locale.ROOT);
    }
}
