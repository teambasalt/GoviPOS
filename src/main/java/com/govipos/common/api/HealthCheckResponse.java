package com.govipos.common.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Immutable JSON response model mapped from the backend {@code GET /health} endpoint.
 *
 * @param status   API server health status (expected {@code "ok"})
 * @param service  backend service identifier (e.g., {@code "govipos-api"})
 * @param database PostgreSQL connectivity state (expected {@code "connected"})
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HealthCheckResponse(
        String status,
        String service,
        String database
) {

    /**
     * Returns {@code true} only when both the FastAPI server and PostgreSQL database report healthy.
     */
    public boolean isHealthy() {
        return "ok".equalsIgnoreCase(status) && "connected".equalsIgnoreCase(database);
    }
}
