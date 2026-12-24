package com.govipos.inventory.infrastructure.api;

import com.govipos.inventory.domain.model.Category;
import com.govipos.inventory.domain.model.Product;
import com.govipos.inventory.domain.port.ProductApiPort;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HTTP client adapter calling GET /categories and POST /products on the GoviPOS FastAPI backend.
 */
public class ProductApiClient implements ProductApiPort {

    private static final String DEFAULT_BASE_URL = "http://localhost:8000";
    private static final Pattern ID_PATTERN = Pattern.compile("\"id\"\\s*:\\s*(\\d+)");
    private static final Pattern CATEGORY_ITEM_PATTERN =
            Pattern.compile("\\{\\s*\"id\"\\s*:\\s*(\\d+)\\s*,\\s*\"name\"\\s*:\\s*\"([^\"]+)\"\\s*\\}");
    private static final Pattern DETAIL_PATTERN = Pattern.compile("\"detail\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern MSG_PATTERN = Pattern.compile("\"msg\"\\s*:\\s*\"([^\"]+)\"");

    private final String baseUrl;
    private final HttpClient httpClient;

    public ProductApiClient() {
        this(resolveBaseUrl());
    }

    public ProductApiClient(String baseUrl) {
        this(baseUrl, HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build());
    }

    public ProductApiClient(String baseUrl, HttpClient httpClient) {
        String trimmed = baseUrl == null || baseUrl.isBlank() ? DEFAULT_BASE_URL : baseUrl.trim();
        this.baseUrl = trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
        this.httpClient = httpClient;
    }

    @Override
    public CompletableFuture<List<Category>> getCategories() {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/categories"))
                .timeout(Duration.ofSeconds(5))
                .header("Accept", "application/json")
                .GET()
                .build();

        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new IllegalStateException("Failed to load categories (" + response.statusCode() + ").");
                    }
                    String body = response.body() == null ? "" : response.body();
                    List<Category> categories = new ArrayList<>();
                    Matcher matcher = CATEGORY_ITEM_PATTERN.matcher(body);
                    while (matcher.find()) {
                        categories.add(new Category(Integer.parseInt(matcher.group(1)), matcher.group(2)));
                    }
                    return categories;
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

    @Override
    public CompletableFuture<Product> createProduct(Product product) {
        String jsonBody = """
                {
                  "name": "%s",
                  "category_id": %d,
                  "unit": "%s",
                  "min_quantity": %s,
                  "max_quantity": %s,
                  "cost_price": %s,
                  "sale_price": %s
                }""".formatted(
                escapeJson(product.name()),
                product.categoryId(),
                escapeJson(product.unit()),
                product.minQuantity().toPlainString(),
                product.maxQuantity().toPlainString(),
                product.costPrice().toPlainString(),
                product.salePrice().toPlainString()
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/products"))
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
                        return new Product(
                                createdId,
                                product.name(),
                                product.categoryId(),
                                product.unit(),
                                product.minQuantity(),
                                product.maxQuantity(),
                                product.costPrice(),
                                product.salePrice(),
                                "active"
                        );
                    }
                    if (status == 409) {
                        String detail = extractString(DETAIL_PATTERN, body);
                        throw new IllegalStateException(
                                detail != null ? detail : "An item with that name already exists.");
                    }
                    if (status == 422) {
                        String msg = extractString(MSG_PATTERN, body);
                        if (msg == null) {
                            msg = extractString(DETAIL_PATTERN, body);
                        }
                        throw new IllegalArgumentException(
                                msg != null ? msg : "Invalid item details. Please check all fields.");
                    }
                    throw new IllegalStateException("Server error (" + status + "). Could not save item.");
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
