package com.govipos.login.domain.model;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Immutable response payload returned by {@code POST /auth/verify-credentials}
 * when a Staff ID and password match the stored Argon2id hash.
 *
 * @param verified whether the Staff ID and password matched
 * @param staffId  normalized Staff ID (e.g., {@code EMP-00001})
 * @param fullName staff member's display name
 * @param message  backend confirmation message
 */
public record CredentialVerificationResponse(
        @JsonProperty("verified") boolean verified,
        @JsonProperty("staff_id") String staffId,
        @JsonProperty("full_name") String fullName,
        @JsonProperty("message") String message
) {
}
