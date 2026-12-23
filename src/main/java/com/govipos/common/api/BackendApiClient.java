package com.govipos.common.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.govipos.login.domain.model.CredentialVerificationResponse;
import com.govipos.login.domain.model.RoleOption;
import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Reusable, non-blocking HTTP client for communicating with the GoviPOS FastAPI backend.
 *
 * <p>Uses Java's built-in {@link HttpClient#sendAsync} so network operations never block the
 * JavaFX Application Thread, and Jackson {@link ObjectMapper} for JSON serialization and
 * deserialization.
 */
public class BackendApiClient {

    private final ApiClientConfig config;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public BackendApiClient() {
        this(ApiClientConfig.loadDefault());
    }

    public BackendApiClient(ApiClientConfig config) {
        this(
                Objects.requireNonNull(config, "config must not be null"),
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(config.connectTimeout())
                        .build(),
                createDefaultObjectMapper()
        );
    }

    public BackendApiClient(ApiClientConfig config, HttpClient httpClient, ObjectMapper objectMapper) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    public ApiClientConfig getConfig() {
        return config;
    }

    /**
     * Checks whether the GoviPOS FastAPI server and PostgreSQL database are reachable.
     */
    public CompletableFuture<HealthCheckResponse> checkHealthAsync() {
        return getAsync("/health", HealthCheckResponse.class);
    }

    /**
     * Fetches the available staff roles asynchronously from {@code GET /auth/roles}.
     */
    public CompletableFuture<List<RoleOption>> fetchRolesAsync() {
        return getAsync("/auth/roles", new TypeReference<List<RoleOption>>() {})
                .thenApply(roles -> roles == null ? List.of() : List.copyOf(roles));
    }

    /**
     * Verifies a Staff ID, password, account status, and assigned role asynchronously against
     * {@code POST /auth/verify-credentials}.
     */
    public CompletableFuture<CredentialVerificationResponse> verifyCredentialsAsync(
            String staffId,
            String password,
            String roleCode
    ) {
        return postAsync(
                "/auth/verify-credentials",
                new CredentialVerifyPayload(staffId, password, roleCode),
                CredentialVerificationResponse.class
        );
    }

    /**
     * Sends an asynchronous HTTP GET request and deserializes the JSON response body.
     */
    public <T> CompletableFuture<T> getAsync(String endpointPath, Class<T> responseType) {
        Objects.requireNonNull(responseType, "responseType must not be null");
        HttpRequest request = baseRequestBuilder(endpointPath)
                .GET()
                .build();
        return executeAsync(request, body -> deserialize(body, responseType));
    }

    /**
     * Sends an asynchronous HTTP GET request and deserializes generic JSON responses (e.g., lists).
     */
    public <T> CompletableFuture<T> getAsync(String endpointPath, TypeReference<T> responseType) {
        Objects.requireNonNull(responseType, "responseType must not be null");
        HttpRequest request = baseRequestBuilder(endpointPath)
                .GET()
                .build();
        return executeAsync(request, body -> deserialize(body, responseType));
    }

    /**
     * Sends an asynchronous HTTP POST request with a JSON payload and deserializes the JSON response.
     */
    public <T> CompletableFuture<T> postAsync(String endpointPath, Object requestBody, Class<T> responseType) {
        Objects.requireNonNull(responseType, "responseType must not be null");
        String jsonPayload;
        try {
            jsonPayload = objectMapper.writeValueAsString(requestBody);
        } catch (JsonProcessingException ex) {
            return CompletableFuture.failedFuture(
                    ApiException.serializationError("Failed to serialize request body to JSON.", ex)
            );
        }

        HttpRequest request = baseRequestBuilder(endpointPath)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonPayload, StandardCharsets.UTF_8))
                .build();
        return executeAsync(request, body -> deserialize(body, responseType));
    }

    private HttpRequest.Builder baseRequestBuilder(String endpointPath) {
        return HttpRequest.newBuilder()
                .uri(config.resolveUri(endpointPath))
                .timeout(config.requestTimeout())
                .header("Accept", "application/json");
    }

    private <T> CompletableFuture<T> executeAsync(HttpRequest request, ResponseParser<T> parser) {
        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .handle((response, error) -> {
                    if (error != null) {
                        throw translateTransportError(error);
                    }
                    int status = response.statusCode();
                    String body = response.body() == null ? "" : response.body();
                    if (status >= 200 && status < 300) {
                        return parser.parse(body);
                    }
                    throw ApiException.httpError(status, extractErrorMessage(status, body));
                });
    }

    private ApiException translateTransportError(Throwable error) {
        Throwable cause = unwrapCompletionException(error);
        if (cause instanceof ApiException apiException) {
            return apiException;
        }
        if (cause instanceof HttpConnectTimeoutException || cause instanceof HttpTimeoutException) {
            return ApiException.timeout(
                    "Connection to GoviPOS backend timed out. Please try again.",
                    cause
            );
        }
        if (cause instanceof ConnectException || cause instanceof IOException) {
            return ApiException.connectionError(
                    "Cannot connect to GoviPOS backend server at " + config.baseUrl()
                            + ". Please ensure the backend server is running.",
                    cause
            );
        }
        return ApiException.connectionError(
                "Unexpected communication error while contacting GoviPOS backend server.",
                cause
        );
    }

    private String extractErrorMessage(int statusCode, String body) {
        if (body != null && !body.isBlank()) {
            try {
                JsonNode root = objectMapper.readTree(body);
                JsonNode detail = root.get("detail");
                if (detail != null) {
                    if (detail.isTextual() && !detail.asText().isBlank()) {
                        return detail.asText();
                    }
                    if (detail.isArray() && !detail.isEmpty()) {
                        JsonNode first = detail.get(0);
                        JsonNode msg = first.get("msg");
                        if (msg != null && msg.isTextual() && !msg.asText().isBlank()) {
                            return msg.asText();
                        }
                    }
                }
            } catch (JsonProcessingException ignored) {
                // Fall back to generic HTTP status message if response is not JSON
            }
        }
        if (statusCode == 503) {
            return "Backend service or database is currently unavailable (HTTP 503).";
        }
        return "Backend server returned an error (HTTP " + statusCode + ").";
    }

    private <T> T deserialize(String body, Class<T> responseType) {
        try {
            return objectMapper.readValue(body, responseType);
        } catch (JsonProcessingException ex) {
            throw ApiException.serializationError("Invalid JSON response received from GoviPOS backend.", ex);
        }
    }

    private <T> T deserialize(String body, TypeReference<T> responseType) {
        try {
            return objectMapper.readValue(body, responseType);
        } catch (JsonProcessingException ex) {
            throw ApiException.serializationError("Invalid JSON response received from GoviPOS backend.", ex);
        }
    }

    private static Throwable unwrapCompletionException(Throwable error) {
        Throwable current = error;
        while (current instanceof CompletionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static ObjectMapper createDefaultObjectMapper() {
        return new ObjectMapper()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    private record CredentialVerifyPayload(
            @JsonProperty("staff_id") String staffId,
            @JsonProperty("password") String password,
            @JsonProperty("role_code") String roleCode
    ) {}

    @FunctionalInterface
    private interface ResponseParser<T> {
        T parse(String body);
    }
}
