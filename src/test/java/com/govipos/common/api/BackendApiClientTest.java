package com.govipos.common.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.login.domain.model.RoleOption;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Automated JUnit 5 tests for {@link ApiClientConfig} and {@link BackendApiClient}.
 *
 * <p>Uses JDK's embedded {@link HttpServer} on an ephemeral local port so tests verify
 * real HTTP/JSON communication, error handling, and timeouts without external dependencies.
 */
class BackendApiClientTest {

    private HttpServer server;

    private record PingRequest(String message) {}

    private record PongResponse(String reply) {}

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    @Test
    void normalizesConfigurableBaseUrlAndResolvesEndpointUris(@TempDir Path tempDir) throws IOException {
        ApiClientConfig explicit = ApiClientConfig.of("http://127.0.0.1:9000/");
        assertEquals("http://127.0.0.1:9000", explicit.baseUrl());
        assertEquals("http://127.0.0.1:9000/health", explicit.resolveUri("/health").toString());
        assertEquals("http://127.0.0.1:9000/health", explicit.resolveUri("health").toString());

        String previousUrlProp = System.getProperty("govipos.api.url");
        try {
            System.setProperty("govipos.api.url", "http://127.0.0.1:8123/");
            ApiClientConfig fromProp = ApiClientConfig.loadFrom(List.of());
            assertEquals("http://127.0.0.1:8123", fromProp.baseUrl());
        } finally {
            if (previousUrlProp != null) {
                System.setProperty("govipos.api.url", previousUrlProp);
            } else {
                System.clearProperty("govipos.api.url");
            }
        }

        if (System.getenv("GOVIPOS_API_URL") == null) {
            Path envFile = tempDir.resolve(".env");
            Files.writeString(envFile, "GOVIPOS_API_URL=\"http://localhost:8081/\"\n", StandardCharsets.UTF_8);
            ApiClientConfig fromFile = ApiClientConfig.loadFrom(List.of(envFile));
            assertEquals("http://localhost:8081", fromFile.baseUrl());
        }
    }

    @Test
    void checkHealthAsyncParsesHealthyJsonResponse() throws IOException {
        String baseUrl = startServer("/health", exchange -> {
            assertEquals("GET", exchange.getRequestMethod());
            sendJson(exchange, 200, """
                    {"status":"ok","service":"govipos-api","database":"connected"}""");
        });

        BackendApiClient client = new BackendApiClient(ApiClientConfig.of(baseUrl));
        HealthCheckResponse response = client.checkHealthAsync().join();

        assertEquals("ok", response.status());
        assertEquals("govipos-api", response.service());
        assertEquals("connected", response.database());
        assertTrue(response.isHealthy());
    }

    @Test
    void postAsyncSerializesJsonRequestAndDeserializesJsonResponse() throws IOException {
        String baseUrl = startServer("/echo", exchange -> {
            assertEquals("POST", exchange.getRequestMethod());
            String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
            assertTrue(contentType != null && contentType.startsWith("application/json"));

            String requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(requestBody.contains("\"message\":\"ping\""));
            sendJson(exchange, 200, "{\"reply\":\"pong\"}");
        });

        BackendApiClient client = new BackendApiClient(ApiClientConfig.of(baseUrl));
        PongResponse response = client.postAsync("/echo", new PingRequest("ping"), PongResponse.class).join();

        assertEquals("pong", response.reply());
    }

    @Test
    void checkHealthAsyncTranslates503DatabaseErrorToHttpApiException() throws IOException {
        String baseUrl = startServer("/health", exchange ->
                sendJson(exchange, 503, "{\"detail\":\"Database connection unavailable.\"}")
        );

        BackendApiClient client = new BackendApiClient(ApiClientConfig.of(baseUrl));
        CompletionException thrown = assertThrows(
                CompletionException.class,
                () -> client.checkHealthAsync().join()
        );

        ApiException apiEx = assertInstanceOf(ApiException.class, thrown.getCause());
        assertEquals(ApiException.ErrorType.HTTP_ERROR, apiEx.getErrorType());
        assertEquals(503, apiEx.getStatusCode());
        assertEquals("Database connection unavailable.", apiEx.getMessage());
    }

    @Test
    void checkHealthAsyncTranslatesUnreachableServerToConnectionError() throws IOException {
        int unusedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            unusedPort = socket.getLocalPort();
        }

        ApiClientConfig config = ApiClientConfig.of(
                "http://127.0.0.1:" + unusedPort,
                Duration.ofSeconds(2),
                Duration.ofSeconds(2)
        );
        BackendApiClient client = new BackendApiClient(config);

        CompletionException thrown = assertThrows(
                CompletionException.class,
                () -> client.checkHealthAsync().join()
        );

        ApiException apiEx = assertInstanceOf(ApiException.class, thrown.getCause());
        assertEquals(ApiException.ErrorType.CONNECTION_ERROR, apiEx.getErrorType());
        assertTrue(apiEx.getMessage().contains("Cannot connect"));
    }

    @Test
    void checkHealthAsyncTranslatesSlowResponseToTimeoutError() throws IOException {
        String baseUrl = startServer("/health", exchange -> {
            try {
                Thread.sleep(600);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            sendJson(exchange, 200, "{\"status\":\"ok\",\"service\":\"govipos-api\",\"database\":\"connected\"}");
        });

        ApiClientConfig shortTimeoutConfig = ApiClientConfig.of(
                baseUrl,
                Duration.ofSeconds(2),
                Duration.ofMillis(150)
        );
        BackendApiClient client = new BackendApiClient(shortTimeoutConfig);

        CompletionException thrown = assertThrows(
                CompletionException.class,
                () -> client.checkHealthAsync().join()
        );

        ApiException apiEx = assertInstanceOf(ApiException.class, thrown.getCause());
        assertEquals(ApiException.ErrorType.TIMEOUT, apiEx.getErrorType());
        assertTrue(apiEx.getMessage().toLowerCase().contains("timed out"));
    }

    @Test
    void fetchRolesAsyncParsesRoleListJsonResponse() throws IOException {
        String baseUrl = startServer("/auth/roles", exchange -> {
            assertEquals("GET", exchange.getRequestMethod());
            sendJson(exchange, 200, """
                    [
                      {"id":1,"code":"ADMIN","name":"Admin"},
                      {"id":2,"code":"BRANCH_MANAGER","name":"Branch Manager"},
                      {"id":3,"code":"CASHIER","name":"Cashier"},
                      {"id":4,"code":"INVENTORY_MANAGER","name":"Inventory Manager"}
                    ]""");
        });

        BackendApiClient client = new BackendApiClient(ApiClientConfig.of(baseUrl));
        List<RoleOption> roles = client.fetchRolesAsync().join();

        assertEquals(4, roles.size());
        assertEquals(new RoleOption(1, "ADMIN", "Admin"), roles.get(0));
        assertEquals(new RoleOption(3, "CASHIER", "Cashier"), roles.get(2));
    }

    @Test
    void fetchRolesAsyncHandlesEmptyRoleList() throws IOException {
        String baseUrl = startServer("/auth/roles", exchange -> sendJson(exchange, 200, "[]"));

        BackendApiClient client = new BackendApiClient(ApiClientConfig.of(baseUrl));
        List<RoleOption> roles = client.fetchRolesAsync().join();

        assertTrue(roles.isEmpty());
    }

    @Test
    void fetchRolesAsyncTranslates503DatabaseErrorToHttpApiException() throws IOException {
        String baseUrl = startServer("/auth/roles", exchange ->
                sendJson(
                        exchange,
                        503,
                        "{\"detail\":\"Unable to load staff roles because the database is unavailable.\"}"
                )
        );

        BackendApiClient client = new BackendApiClient(ApiClientConfig.of(baseUrl));
        CompletionException thrown = assertThrows(
                CompletionException.class,
                () -> client.fetchRolesAsync().join()
        );

        ApiException apiEx = assertInstanceOf(ApiException.class, thrown.getCause());
        assertEquals(ApiException.ErrorType.HTTP_ERROR, apiEx.getErrorType());
        assertEquals(503, apiEx.getStatusCode());
        assertEquals(
                "Unable to load staff roles because the database is unavailable.",
                apiEx.getMessage()
        );
    }

    @Test
    void fetchRolesAsyncTranslatesMalformedJsonToSerializationError() throws IOException {
        String baseUrl = startServer("/auth/roles", exchange -> sendJson(exchange, 200, "{not-valid-json"));

        BackendApiClient client = new BackendApiClient(ApiClientConfig.of(baseUrl));
        CompletionException thrown = assertThrows(
                CompletionException.class,
                () -> client.fetchRolesAsync().join()
        );

        ApiException apiEx = assertInstanceOf(ApiException.class, thrown.getCause());
        assertEquals(ApiException.ErrorType.SERIALIZATION_ERROR, apiEx.getErrorType());
    }

    private String startServer(String path, ExchangeHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext(path, exchange -> {
            try {
                handler.handle(exchange);
            } finally {
                exchange.close();
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static void sendJson(HttpExchange exchange, int statusCode, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @FunctionalInterface
    private interface ExchangeHandler {
        void handle(HttpExchange exchange) throws IOException;
    }
}
