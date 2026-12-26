package com.govipos.login.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Locale;
import java.util.Optional;

/**
 * Immutable response payload returned by {@code POST /auth/verify-credentials}
 * when a Staff ID, Argon2id password hash, active account status, and assigned role are verified.
 *
 * @param verified      whether the Staff ID and password matched
 * @param staffId       normalized Staff ID (e.g., {@code EMP-00001})
 * @param fullName      staff member's display name
 * @param accountStatus shared account status from {@code user_accounts.status} (e.g., {@code ACTIVE})
 * @param roleCode      verified assigned role code from {@code roles.code} (e.g., {@code ADMIN})
 * @param roleName      verified assigned role display name from {@code roles.name} (e.g., {@code Admin})
 * @param message       backend confirmation message
 */
public record CredentialVerificationResponse(
        @JsonProperty("verified") boolean verified,
        @JsonProperty("staff_id") String staffId,
        @JsonProperty("full_name") String fullName,
        @JsonProperty("account_status") String accountStatus,
        @JsonProperty("role_code") String roleCode,
        @JsonProperty("role_name") String roleName,
        @JsonProperty("message") String message
) {

    public static final String ACTIVE_STATUS = "ACTIVE";

    // Tell Jackson to use this full constructor when reading the backend JSON response.
    @JsonCreator
    public CredentialVerificationResponse {
    }

    // Convenience constructor when role details are omitted in legacy unit tests.
    public CredentialVerificationResponse(
            boolean verified,
            String staffId,
            String fullName,
            String accountStatus,
            String message
    ) {
        this(verified, staffId, fullName, accountStatus, null, null, message);
    }

    // Convenience constructor for existing tests that omit accountStatus and role details.
    public CredentialVerificationResponse(
            boolean verified,
            String staffId,
            String fullName,
            String message
    ) {
        this(verified, staffId, fullName, verified ? ACTIVE_STATUS : null, null, null, message);
    }

    // Return true only when the staff account status is ACTIVE.
    public boolean isActive() {
        return ACTIVE_STATUS.equalsIgnoreCase(accountStatus);
    }

    // Confirm the backend verified the exact role selected on the login form.
    public boolean hasVerifiedRole(String expectedRoleCode) {
        return roleCode != null
                && !roleCode.isBlank()
                && expectedRoleCode != null
                && roleCode.trim().equalsIgnoreCase(expectedRoleCode.trim());
    }

    // Map the verified database role code to a known StaffRole enum constant if available.
    public Optional<StaffRole> verifiedStaffRole() {
        if (roleCode == null || roleCode.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(StaffRole.valueOf(roleCode.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    // Build the exact role-based login success message for the verified role.
    public String loginSuccessMessage() {
        Optional<StaffRole> mappedRole = verifiedStaffRole();
        if (mappedRole.isPresent()) {
            return mappedRole.get().redirectPreviewMessage();
        }
        if (roleName != null && !roleName.isBlank()) {
            return "Login successful. Redirecting to " + roleName.trim() + " Dashboard.";
        }
        return message != null ? message : "Login successful.";
    }
}
