package com.govipos.login.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Immutable response payload returned by {@code POST /auth/verify-credentials}
 * when a Staff ID, Argon2id password hash, and active account status are verified.
 *
 * @param verified      whether the Staff ID and password matched
 * @param staffId       normalized Staff ID (e.g., {@code EMP-00001})
 * @param fullName      staff member's display name
 * @param accountStatus shared account status from {@code user_accounts.status} (e.g., {@code ACTIVE})
 * @param message       backend confirmation message
 */
public record CredentialVerificationResponse(
        @JsonProperty("verified") boolean verified,
        @JsonProperty("staff_id") String staffId,
        @JsonProperty("full_name") String fullName,
        @JsonProperty("account_status") String accountStatus,
        @JsonProperty("message") String message
) {

    public static final String ACTIVE_STATUS = "ACTIVE";

    // Tell Jackson to use this full constructor when reading the backend JSON response.
    @JsonCreator
    public CredentialVerificationResponse {
    }

    // Convenience constructor for existing tests that omit accountStatus.
    public CredentialVerificationResponse(
            boolean verified,
            String staffId,
            String fullName,
            String message
    ) {
        this(verified, staffId, fullName, verified ? ACTIVE_STATUS : null, message);
    }

    // Return true only when the staff account status is ACTIVE.
    public boolean isActive() {
        return ACTIVE_STATUS.equalsIgnoreCase(accountStatus);
    }
}
