package com.govipos.login.domain.model;

import java.util.Optional;

/**
 * Immutable data transfer record representing a staff login form submission.
 *
 * <p>Kept independent of JavaFX and persistence frameworks so it can be passed
 * directly into future SQLite/PostgreSQL authentication services.
 *
 * @param role            selected GoviPOS staff role
 * @param staffId         trimmed staff identifier (e.g., {@code EMP-84021})
 * @param password        entered staff password (never logged in plain text)
 * @param rememberProfile whether the user opted to remember this staff profile locally
 */
public record LoginRequest(
        StaffRole role,
        String staffId,
        String password,
        boolean rememberProfile
) {

    /**
     * Validates that all required login fields are provided before authentication.
     *
     * @return an {@link Optional} containing a user-facing validation message if invalid,
     *         or {@link Optional#empty()} when all fields are valid
     */
    public Optional<String> validate() {
        if (role == null) {
            return Optional.of("Please select your assigned staff role.");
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
     * Returns the Staff ID normalized with leading and trailing whitespace removed.
     */
    public String normalizedStaffId() {
        return staffId == null ? "" : staffId.trim();
    }
}
