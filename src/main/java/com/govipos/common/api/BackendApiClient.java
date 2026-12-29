package com.govipos.common.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.govipos.common.auth.AuthenticatedSession;
import com.govipos.common.auth.LogoutResult;
import com.govipos.common.auth.SessionManager;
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
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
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
    private final SessionManager sessionManager;

    public BackendApiClient() {
        this(ApiClientConfig.loadDefault(), SessionManager.getInstance());
    }

    public BackendApiClient(ApiClientConfig config) {
        this(config, SessionManager.getInstance());
    }

    public BackendApiClient(ApiClientConfig config, SessionManager sessionManager) {
        this(
                Objects.requireNonNull(config, "config must not be null"),
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(config.connectTimeout())
                        .build(),
                createDefaultObjectMapper(),
                Objects.requireNonNull(sessionManager, "sessionManager must not be null")
        );
    }

    public BackendApiClient(ApiClientConfig config, HttpClient httpClient, ObjectMapper objectMapper) {
        this(config, httpClient, objectMapper, SessionManager.getInstance());
    }

    public BackendApiClient(
            ApiClientConfig config,
            HttpClient httpClient,
            ObjectMapper objectMapper,
            SessionManager sessionManager
    ) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.sessionManager = Objects.requireNonNull(sessionManager, "sessionManager must not be null");
    }

    public ApiClientConfig getConfig() {
        return config;
    }

    public SessionManager getSessionManager() {
        return sessionManager;
    }

    /**
     * Checks whether the GoviPOS FastAPI server and PostgreSQL database are reachable.
     */
    public CompletableFuture<HealthCheckResponse> checkHealthAsync() {
        HttpRequest request = baseRequestBuilder("/health", false)
                .GET()
                .build();
        return executeAsync(request, false, body -> deserialize(body, HealthCheckResponse.class));
    }

    /**
     * Fetches the available staff roles asynchronously from {@code GET /auth/roles}.
     */
    public CompletableFuture<List<RoleOption>> fetchRolesAsync() {
        HttpRequest request = baseRequestBuilder("/auth/roles", false)
                .GET()
                .build();
        return executeAsync(
                request,
                false,
                body -> deserialize(body, new TypeReference<List<RoleOption>>() {})
        ).thenApply(roles -> roles == null ? List.of() : List.copyOf(roles));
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
        return sendJsonBodyAsync(
                "POST",
                "/auth/verify-credentials",
                new CredentialVerifyPayload(staffId, password, roleCode),
                CredentialVerificationResponse.class,
                false
        );
    }

    /**
     * Authenticates a staff member against {@code POST /auth/login} and returns a server-backed
     * {@link AuthenticatedSession} containing the Bearer token, permissions, branch, and dashboard target.
     */
    public CompletableFuture<AuthenticatedSession> loginSessionAsync(
            String staffId,
            String password,
            String roleCode
    ) {
        return sendJsonBodyAsync(
                "POST",
                "/auth/login",
                new CredentialVerifyPayload(staffId, password, roleCode),
                AuthenticatedSession.class,
                false
        );
    }

    /**
     * Validates the current Bearer session and loads live profile, role, branch, and permissions
     * from {@code GET /auth/me}.
     */
    public CompletableFuture<AuthenticatedSession> fetchCurrentSessionAsync() {
        return getAsync("/auth/me", AuthenticatedSession.class);
    }

    /**
     * Revokes the current Bearer session on the server via {@code POST /auth/logout}.
     */
    public CompletableFuture<LogoutResult> logoutSessionAsync() {
        boolean hasBearer = sessionManager.activeAccessToken().isPresent();
        HttpRequest request = baseRequestBuilder("/auth/logout", true)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        return executeAsync(request, hasBearer, body -> deserialize(body, LogoutResult.class));
    }

    /**
     * Sends an asynchronous HTTP GET request and deserializes the JSON response body.
     */
    public <T> CompletableFuture<T> getAsync(String endpointPath, Class<T> responseType) {
        Objects.requireNonNull(responseType, "responseType must not be null");
        boolean hasBearer = sessionManager.activeAccessToken().isPresent();
        HttpRequest request = baseRequestBuilder(endpointPath, true)
                .GET()
                .build();
        return executeAsync(request, hasBearer, body -> deserialize(body, responseType));
    }

    /**
     * Sends an asynchronous HTTP GET request and deserializes generic JSON responses (e.g., lists).
     */
    public <T> CompletableFuture<T> getAsync(String endpointPath, TypeReference<T> responseType) {
        Objects.requireNonNull(responseType, "responseType must not be null");
        boolean hasBearer = sessionManager.activeAccessToken().isPresent();
        HttpRequest request = baseRequestBuilder(endpointPath, true)
                .GET()
                .build();
        return executeAsync(request, hasBearer, body -> deserialize(body, responseType));
    }

    /**
     * Sends an asynchronous HTTP POST request with a JSON payload and deserializes the JSON response.
     */
    public <T> CompletableFuture<T> postAsync(String endpointPath, Object requestBody, Class<T> responseType) {
        return sendJsonBodyAsync("POST", endpointPath, requestBody, responseType, true);
    }

    /**
     * Sends an asynchronous HTTP PATCH request with a JSON payload and deserializes the JSON response.
     */
    public <T> CompletableFuture<T> patchAsync(String endpointPath, Object requestBody, Class<T> responseType) {
        return sendJsonBodyAsync("PATCH", endpointPath, requestBody, responseType, true);
    }

    private <T> CompletableFuture<T> sendJsonBodyAsync(
            String httpMethod,
            String endpointPath,
            Object requestBody,
            Class<T> responseType,
            boolean attachBearerToken
    ) {
        Objects.requireNonNull(responseType, "responseType must not be null");
        String jsonPayload;
        try {
            jsonPayload = objectMapper.writeValueAsString(requestBody);
        } catch (JsonProcessingException ex) {
            return CompletableFuture.failedFuture(
                    ApiException.serializationError("Failed to serialize request body to JSON.", ex)
            );
        }

        boolean hasBearer = attachBearerToken && sessionManager.activeAccessToken().isPresent();
        HttpRequest request = baseRequestBuilder(endpointPath, attachBearerToken)
                .header("Content-Type", "application/json")
                .method(httpMethod, HttpRequest.BodyPublishers.ofString(jsonPayload, StandardCharsets.UTF_8))
                .build();
        return executeAsync(request, hasBearer, body -> deserialize(body, responseType));
    }

    private HttpRequest.Builder baseRequestBuilder(String endpointPath, boolean attachBearerToken) {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(config.resolveUri(endpointPath))
                .timeout(config.requestTimeout())
                .header("Accept", "application/json");

        if (attachBearerToken) {
            Optional<String> activeToken = sessionManager.activeAccessToken();
            activeToken.ifPresent(token -> builder.header("Authorization", "Bearer " + token));
        }
        return builder;
    }

    private <T> CompletableFuture<T> executeAsync(
            HttpRequest request,
            boolean authenticatedRequest,
            ResponseParser<T> parser
    ) {
        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .handle((response, error) -> {
                    if (error != null) {
                        ApiException translated = translateTransportError(error);
                        if (translated.getErrorType() == ApiException.ErrorType.CONNECTION_ERROR
                                || translated.getErrorType() == ApiException.ErrorType.TIMEOUT) {
                            sessionManager.markOnlineConnected(false);
                        }
                        throw translated;
                    }
                    sessionManager.markOnlineConnected(true);
                    int status = response.statusCode();
                    String body = response.body() == null ? "" : response.body();
                    if (status >= 200 && status < 300) {
                        return parser.parse(body);
                    }
                    String errorMessage = extractErrorMessage(status, body);
                    if (authenticatedRequest && shouldInvalidateSession(status, errorMessage)) {
                        sessionManager.invalidateSession(errorMessage);
                    }
                    throw ApiException.httpError(status, errorMessage);
                });
    }

    private static boolean shouldInvalidateSession(int statusCode, String detailMessage) {
        if (statusCode == 401) {
            return true;
        }
        if (statusCode != 403 || detailMessage == null || detailMessage.isBlank()) {
            return false;
        }
        String lower = detailMessage.toLowerCase(Locale.ROOT);
        return lower.contains("staff account is ")
                || lower.contains("assigned role has changed")
                || lower.contains("assigned store branch")
                || lower.contains("active store branch is assigned")
                || lower.contains("permission to access its dashboard");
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
