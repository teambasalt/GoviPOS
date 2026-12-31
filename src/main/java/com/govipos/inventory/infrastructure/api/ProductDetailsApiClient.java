package com.govipos.inventory.infrastructure.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.govipos.common.api.ApiClientConfig;
import com.govipos.inventory.domain.model.BatchPageResult;
import com.govipos.inventory.domain.model.BatchUpdateRequest;
import com.govipos.inventory.domain.model.Category;
import com.govipos.inventory.domain.model.ProductBatchDetail;
import com.govipos.inventory.domain.model.ProductDetailsSummary;
import com.govipos.inventory.domain.port.ProductDetailsApiPort;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * HTTP client calling /inventory/batches/summary, /inventory/batches, /categories,
 * and PATCH /inventory/batches/{id} on the FastAPI backend.
 */
public class ProductDetailsApiClient implements ProductDetailsApiPort {

    private final ApiClientConfig config;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public ProductDetailsApiClient() {
        this(ApiClientConfig.loadDefault());
    }

    public ProductDetailsApiClient(ApiClientConfig config) {
        this(
                Objects.requireNonNull(config, "config must not be null"),
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(config.connectTimeout())
                        .build(),
                new ObjectMapper()
        );
    }

    public ProductDetailsApiClient(ApiClientConfig config, HttpClient httpClient, ObjectMapper objectMapper) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    @Override
    public CompletableFuture<ProductDetailsSummary> getSummary() {
        return sendJson("GET", "/inventory/batches/summary", null)
                .thenApply(root -> new ProductDetailsSummary(
                        root.path("total_batches").asInt(0),
                        root.path("low_stock_batches").asInt(0),
                        root.path("expired_batches").asInt(0)
                ));
    }

    @Override
    public CompletableFuture<BatchPageResult> getBatches(
            String search,
            Integer categoryId,
            String stockFilter,
            int page,
            int pageSize
    ) {
        StringBuilder path = new StringBuilder("/inventory/batches?page=")
                .append(Math.max(1, page))
                .append("&page_size=")
                .append(Math.max(1, pageSize));
        if (search != null && !search.isBlank()) {
            path.append("&search=").append(URLEncoder.encode(search.trim(), StandardCharsets.UTF_8));
        }
        if (categoryId != null && categoryId > 0) {
            path.append("&category_id=").append(categoryId);
        }
        if (stockFilter != null && !stockFilter.isBlank()) {
            path.append("&stock=").append(URLEncoder.encode(stockFilter.trim(), StandardCharsets.UTF_8));
        }

        return sendJson("GET", path.toString(), null)
                .thenApply(root -> {
                    List<ProductBatchDetail> items = new ArrayList<>();
                    JsonNode arr = root.get("items");
                    if (arr != null && arr.isArray()) {
                        for (JsonNode n : arr) {
                            items.add(new ProductBatchDetail(
                                    n.path("id").asInt(),
                                    n.path("batch_no").asText(""),
                                    n.path("item_name").asText(""),
                                    n.path("category").asText(""),
                                    n.path("category_id").asInt(),
                                    parseDecimal(n.get("qty_received")),
                                    parseDecimal(n.get("qty_remaining")),
                                    n.path("unit").asText(""),
                                    parseDecimal(n.get("min_quantity")),
                                    parseDate(n.get("mfg_date")),
                                    parseDate(n.get("expiry_date")),
                                    parseDecimal(n.get("cost_price")),
                                    parseDecimal(n.get("sale_price")),
                                    n.path("is_low_stock").asBoolean(false)
                            ));
                        }
                    }
                    return new BatchPageResult(
                            items,
                            root.path("total").asInt(0),
                            root.path("page").asInt(page),
                            root.path("page_size").asInt(pageSize)
                    );
                });
    }

    @Override
    public CompletableFuture<List<Category>> getCategories() {
        return sendJson("GET", "/categories", null)
                .thenApply(root -> {
                    List<Category> categories = new ArrayList<>();
                    if (root != null && root.isArray()) {
                        for (JsonNode n : root) {
                            categories.add(new Category(n.path("id").asInt(), n.path("name").asText("")));
                        }
                    }
                    return categories;
                });
    }

    @Override
    public CompletableFuture<Void> updateBatch(int batchId, BatchUpdateRequest request) {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("batch_no", request.batchNo());
        if (request.mfgDate() != null) {
            body.put("mfg_date", request.mfgDate().toString());
        } else {
            body.putNull("mfg_date");
        }
        if (request.expiryDate() != null) {
            body.put("expiry_date", request.expiryDate().toString());
        } else {
            body.putNull("expiry_date");
        }
        body.put("sale_price", request.salePrice());

        return sendJson("PATCH", "/inventory/batches/" + batchId, body.toString())
                .thenApply(ignored -> null);
    }

    private CompletableFuture<JsonNode> sendJson(String method, String path, String jsonBody) {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(config.baseUrl() + path))
                .timeout(config.requestTimeout())
                .header("Accept", "application/json");
        if (jsonBody != null) {
            builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }

        return httpClient.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    String body = response.body() == null ? "" : response.body();
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new IllegalStateException(extractErrorMessage(body, response.statusCode()));
                    }
                    try {
                        return body.isBlank() ? objectMapper.createObjectNode() : objectMapper.readTree(body);
                    } catch (IOException e) {
                        throw new IllegalStateException("Invalid server response from " + path, e);
                    }
                })
                .exceptionally(error -> {
                    Throwable cause = error.getCause() != null ? error.getCause() : error;
                    if (cause instanceof IOException) {
                        throw new IllegalStateException("Cannot reach backend server.", cause);
                    }
                    if (cause instanceof RuntimeException re) {
                        throw re;
                    }
                    throw new IllegalStateException("Request failed.", cause);
                });
    }

    private String extractErrorMessage(String body, int statusCode) {
        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode detail = root.get("detail");
            if (detail != null) {
                if (detail.isTextual()) {
                    return detail.asText();
                }
                if (detail.isArray() && !detail.isEmpty()) {
                    JsonNode first = detail.get(0);
                    if (first.has("msg")) {
                        return first.get("msg").asText();
                    }
                }
            }
        } catch (Exception ignored) {
            // Fallback to status code message
        }
        return "Server error (" + statusCode + ").";
    }

    private static BigDecimal parseDecimal(JsonNode node) {
        if (node == null || node.isNull()) {
            return BigDecimal.ZERO;
        }
        if (node.isNumber()) {
            return node.decimalValue();
        }
        try {
            return new BigDecimal(node.asText("0").trim());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private static LocalDate parseDate(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        String text = node.asText("").trim();
        if (text.isEmpty()) {
            return null;
        }
        return LocalDate.parse(text);
    }
}
