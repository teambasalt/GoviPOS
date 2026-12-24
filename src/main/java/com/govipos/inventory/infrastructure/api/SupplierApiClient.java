package com.govipos.inventory.infrastructure.api;

import com.govipos.inventory.domain.model.Supplier;
import com.govipos.inventory.domain.port.SupplierApiPort;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HTTP client adapter sending POST /suppliers requests to the GoviPOS FastAPI backend.
 */
public class SupplierApiClient implements SupplierApiPort {

    private static final String DEFAULT_BASE_URL = "http://localhost:8000";
    private static final Pattern ID_PATTERN = Pattern.compile("\"id\"\\s*:\\s*(\\d+)");
    private static final Pattern DETAIL_PATTERN = Pattern.compile("\"detail\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern MSG_PATTERN = Pattern.compile("\"msg\"\\s*:\\s*\"([^\"]+)\"");

    private final String baseUrl;
    private final HttpClient httpClient;

    public SupplierApiClient() {
        this(resolveBaseUrl());
    }

    public SupplierApiClient(String baseUrl) {
        this(baseUrl, HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build());
    }

    public SupplierApiClient(String baseUrl, HttpClient httpClient) {
        String trimmed = baseUrl == null || baseUrl.isBlank() ? DEFAULT_BASE_URL : baseUrl.trim();
        this.baseUrl = trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
        this.httpClient = httpClient;
    }

    @Override
    public CompletableFuture<Supplier> createSupplier(Supplier supplier) {
        String jsonBody = """
                {
                  "name": "%s",
                  "address": "%s",
                  "contact_number": "%s"
                }""".formatted(
                escapeJson(supplier.supplierName()),
                escapeJson(supplier.supplierAddress()),
                escapeJson(supplier.contactNumber())
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/suppliers"))
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();

        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    int status = response.statusCode();
                    String body = response.body() == null ? "" : response.body();
                    if (status == 201 || (status >= 200 && status < 300)) {
                        Integer createdId = extractInt(ID_PATTERN, body);
                        return new Supplier(
                                createdId,
                                supplier.supplierName(),
                                supplier.supplierAddress(),
                                supplier.contactNumber()
                        );
                    }
                    if (status == 409) {
                        String detail = extractString(DETAIL_PATTERN, body);
                        throw new IllegalStateException(
                                detail != null ? detail : "A supplier with that name already exists.");
                    }
                    if (status == 422) {
                        String msg = extractString(MSG_PATTERN, body);
                        throw new IllegalArgumentException(
                                msg != null ? msg : "Invalid supplier details. Please check all fields.");
                    }
                    throw new IllegalStateException("Server error (" + status + "). Could not save supplier.");
                })
                .exceptionally(error -> {
                    Throwable cause = error.getCause() != null ? error.getCause() : error;
                    if (cause instanceof IOException) {
                        throw new IllegalStateException("Cannot reach backend server");
                    }
                    if (cause instanceof RuntimeException re) {
                        throw re;
                    }
                    throw new IllegalStateException("Cannot reach backend server", cause);
                });
    }

    private static String resolveBaseUrl() {
        String envVal = System.getenv("GOVIPOS_API_URL");
        if (envVal != null && !envVal.isBlank()) {
            return envVal.trim();
        }
        for (Path envPath : new Path[]{Path.of("backend/.env"), Path.of(".env")}) {
            if (Files.isRegularFile(envPath)) {
                try {
                    for (String line : Files.readAllLines(envPath, StandardCharsets.UTF_8)) {
                        String trimmed = line.trim();
                        if (trimmed.startsWith("GOVIPOS_API_URL=")) {
                            String val = trimmed.substring("GOVIPOS_API_URL=".length()).trim();
                            if (!val.isEmpty()) {
                                return val;
                            }
                        }
                    }
                } catch (IOException ignored) {
                    // Fall back to default URL
                }
            }
        }
        return DEFAULT_BASE_URL;
    }

    private static Integer extractInt(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        return m.find() ? Integer.valueOf(m.group(1)) : null;
    }

    private static String extractString(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    private static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }
}
