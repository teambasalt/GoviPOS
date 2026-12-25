package com.govipos.login.application.port;

import com.govipos.common.api.HealthCheckResponse;
import java.util.concurrent.CompletableFuture;

/**
 * Application port decoupling the Login UI from backend HTTP health-check details.
 *
 * <p>Allows {@code LoginController} to verify FastAPI and PostgreSQL connectivity
 * asynchronously without depending directly on {@code HttpClient}.
 */
@FunctionalInterface
public interface BackendHealthChecker {

    /**
     * Performs a non-blocking backend and database connectivity check.
     *
     * @return a {@link CompletableFuture} completing with {@link HealthCheckResponse}
     *         or failing with {@link com.govipos.common.api.ApiException}
     */
    CompletableFuture<HealthCheckResponse> checkHealthAsync();
}
