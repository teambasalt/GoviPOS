package com.govipos.login.application.port;

import com.govipos.login.domain.model.CredentialVerificationResponse;
import java.util.concurrent.CompletableFuture;

/**
 * Application port decoupling the Login UI from backend HTTP credential verification.
 *
 * <p>Allows {@code LoginController} to verify Staff ID and password asynchronously
 * without blocking the JavaFX Application Thread or coupling directly to {@code HttpClient}.
 */
@FunctionalInterface
public interface CredentialVerifier {

    /**
     * Verifies the normalized Staff ID, entered password, and selected role code against the backend API.
     *
     * @param staffId  normalized Staff ID (e.g., {@code EMP-00001})
     * @param password entered plain-text password (sent only over request payload, never logged)
     * @param roleCode selected role code (e.g., {@code ADMIN}, {@code CASHIER})
     * @return a {@link CompletableFuture} completing with {@link CredentialVerificationResponse}
     *         or failing with {@link com.govipos.common.api.ApiException}
     */
    CompletableFuture<CredentialVerificationResponse> verifyCredentialsAsync(
            String staffId,
            String password,
            String roleCode
    );
}
