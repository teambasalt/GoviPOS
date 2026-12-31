package com.govipos.inventory.infrastructure.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.govipos.common.api.ApiClientConfig;
import com.govipos.inventory.domain.model.WarehouseSummary;
import com.govipos.inventory.domain.port.InventorySummaryApiPort;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * HTTP client adapter that fetches {@code GET /batches} and {@code GET /products} from the
 * GoviPOS FastAPI backend and computes {@link WarehouseSummary} counts.
 */
public class InventorySummaryApiClient implements InventorySummaryApiPort {

    public record BatchRecord(int productId, BigDecimal quantity, LocalDate expiryDate) {}

    private final ApiClientConfig config;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public InventorySummaryApiClient() {
        this(ApiClientConfig.loadDefault());
    }

    public InventorySummaryApiClient(ApiClientConfig config) {
        this(
                Objects.requireNonNull(config, "config must not be null"),
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(config.connectTimeout())
                        .build(),
                new ObjectMapper()
        );
    }

    public InventorySummaryApiClient(ApiClientConfig config, HttpClient httpClient, ObjectMapper objectMapper) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    @Override
    public CompletableFuture<WarehouseSummary> fetchWarehouseSummary() {
        CompletableFuture<List<BatchRecord>> batchesFuture = getJsonArray("/batches")
                .thenApply(this::parseBatches);
        CompletableFuture<Map<Integer, BigDecimal>> minQuantitiesFuture = getJsonArray("/products")
                .thenApply(this::parseProductMinQuantities);

        return batchesFuture.thenCombine(
                minQuantitiesFuture,
                (batches, minQuantities) -> computeSummary(batches, minQuantities, LocalDate.now())
        );
    }

    public static WarehouseSummary computeSummary(
            List<BatchRecord> batches,
            Map<Integer, BigDecimal> minQuantityByProductId,
            LocalDate referenceDate
    ) {
        if (batches == null || batches.isEmpty()) {
            return WarehouseSummary.empty();
        }
        int totalBatches = batches.size();
        int lowCountAlerts = 0;
        int expiredBatches = 0;

        for (BatchRecord batch : batches) {
            if (batch == null) {
                continue;
            }
            BigDecimal minQty = minQuantityByProductId != null
                    ? minQuantityByProductId.get(batch.productId())
                    : null;
            if (minQty != null && batch.quantity() != null && batch.quantity().compareTo(minQty) < 0) {
                lowCountAlerts++;
            }
            if (batch.expiryDate() != null && referenceDate != null && batch.expiryDate().isBefore(referenceDate)) {
                expiredBatches++;
            }
        }
        return new WarehouseSummary(totalBatches, lowCountAlerts, expiredBatches, lowCountAlerts > 0);
    }

    private CompletableFuture<JsonNode> getJsonArray(String path) {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(config.baseUrl() + path))
                .timeout(config.requestTimeout())
                .header("Accept", "application/json")
                .GET()
                .build();

        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new IllegalStateException(
                                "Failed to load " + path + " (" + response.statusCode() + ").");
                    }
                    try {
                        return objectMapper.readTree(response.body() == null ? "[]" : response.body());
                    } catch (IOException e) {
                        throw new IllegalStateException("Invalid JSON response from " + path, e);
                    }
                })
                .exceptionally(error -> {
                    Throwable cause = error.getCause() != null ? error.getCause() : error;
                    if (cause instanceof IOException) {
                        throw new IllegalStateException("Cannot reach backend server", cause);
                    }
                    if (cause instanceof RuntimeException re) {
                        throw re;
                    }
                    throw new IllegalStateException("Cannot reach backend server", cause);
                });
    }

    private List<BatchRecord> parseBatches(JsonNode root) {
        JsonNode array = unwrapArray(root, "batches", "items", "data");
        List<BatchRecord> batches = new ArrayList<>();
        if (array == null || !array.isArray()) {
            return batches;
        }
        for (JsonNode node : array) {
            int productId = parseIntField(node, "product_id", "productId");
            BigDecimal qty = parseDecimalField(node, "qty_remaining", "quantity", "remaining_qty");
            LocalDate expiry = parseDateField(node, "expiry_date", "expiryDate");
            batches.add(new BatchRecord(productId, qty != null ? qty : BigDecimal.ZERO, expiry));
        }
        return batches;
    }

    private Map<Integer, BigDecimal> parseProductMinQuantities(JsonNode root) {
        JsonNode array = unwrapArray(root, "products", "items", "data");
        Map<Integer, BigDecimal> minQtyMap = new HashMap<>();
        if (array == null || !array.isArray()) {
            return minQtyMap;
        }
        for (JsonNode node : array) {
            int id = parseIntField(node, "id", "product_id");
            BigDecimal minQty = parseDecimalField(node, "min_quantity", "minQuantity");
            if (id > 0 && minQty != null) {
                minQtyMap.put(id, minQty);
            }
        }
        return minQtyMap;
    }

    private static JsonNode unwrapArray(JsonNode root, String... wrapperKeys) {
        if (root == null) {
            return null;
        }
        if (root.isArray()) {
            return root;
        }
        if (root.isObject()) {
            for (String key : wrapperKeys) {
                JsonNode candidate = root.get(key);
                if (candidate != null && candidate.isArray()) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private static int parseIntField(JsonNode node, String... keys) {
        for (String key : keys) {
            JsonNode val = node.get(key);
            if (val != null && !val.isNull()) {
                if (val.isInt() || val.isLong()) {
                    return val.asInt();
                }
                if (val.isTextual()) {
                    try {
                        return Integer.parseInt(val.asText().trim());
                    } catch (NumberFormatException ignored) {
                        // Try next key
                    }
                }
            }
        }
        return -1;
    }

    private static BigDecimal parseDecimalField(JsonNode node, String... keys) {
        for (String key : keys) {
            JsonNode val = node.get(key);
            if (val != null && !val.isNull()) {
                if (val.isNumber()) {
                    return val.decimalValue();
                }
                if (val.isTextual()) {
                    String text = val.asText().trim();
                    if (!text.isEmpty()) {
                        try {
                            return new BigDecimal(text);
                        } catch (NumberFormatException ignored) {
                            // Try next key
                        }
                    }
                }
            }
        }
        return null;
    }

    private static LocalDate parseDateField(JsonNode node, String... keys) {
        for (String key : keys) {
            JsonNode val = node.get(key);
            if (val != null && val.isTextual()) {
                String text = val.asText().trim();
                if (text.isEmpty()) {
                    continue;
                }
                try {
                    return LocalDate.parse(text);
                } catch (Exception ignored) {
                    try {
                        return OffsetDateTime.parse(text).toLocalDate();
                    } catch (Exception ignoredOffset) {
                        try {
                            return LocalDateTime.parse(text).toLocalDate();
                        } catch (Exception ignoredDateTime) {
                            // Try next key
                        }
                    }
                }
            }
        }
        return null;
    }
}
