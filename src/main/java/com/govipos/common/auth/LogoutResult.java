package com.govipos.common.auth;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Immutable response payload returned by {@code POST /auth/logout}.
 */
public record LogoutResult(
        @JsonProperty("logged_out") boolean loggedOut,
        @JsonProperty("message") String message
) {

    @JsonCreator
    public LogoutResult {
        message = message == null ? "" : message.trim();
    }
}
