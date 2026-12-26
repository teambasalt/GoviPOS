package com.govipos.login.application.port;

import com.govipos.login.domain.model.LoginRequest;
import com.govipos.login.domain.model.StaffRole;

/**
 * Application port decoupling the Login UI from backend authentication and database storage.
 *
 * <p>Currently backed by a frontend-only preview handler. Once the database schema and
 * authentication service are implemented, a real implementation can be injected without
 * changing the JavaFX controller or FXML view.
 */
@FunctionalInterface
public interface LoginAuthenticator {

    /**
     * Processes a validated login request and returns an authentication outcome.
     *
     * @param request the submitted login credentials and role selection
     * @return the result of the login attempt
     */
    LoginResult authenticate(LoginRequest request);

    /**
     * Outcome returned by {@link LoginAuthenticator#authenticate(LoginRequest)}.
     *
     * @param authenticated whether sign-in succeeded
     * @param message       user-facing status or error message
     * @param role          authenticated role (used for future dashboard routing)
     */
    record LoginResult(boolean authenticated, String message, StaffRole role) {

        public static LoginResult success(String message, StaffRole role) {
            return new LoginResult(true, message, role);
        }

        public static LoginResult failure(String message) {
            return new LoginResult(false, message, null);
        }
    }
}
