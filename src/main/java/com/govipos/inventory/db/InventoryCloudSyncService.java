package com.govipos.inventory.db;

import com.govipos.inventory.model.InventoryItem;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Synchronizes newly registered inventory items with the Python FastAPI + PostgreSQL cloud database.
 *
 * <p>Supports both the FastAPI REST endpoint ({@code POST /products}) via Java's standard
 * {@link HttpClient} (or Supabase/PostgREST compatible endpoints) and direct PostgreSQL JDBC
 * connection when a PostgreSQL driver is present on the classpath.
 */
public class InventoryCloudSyncService {

    private final CloudDatabaseConfig config;
    private final HttpClient httpClient;

    public InventoryCloudSyncService() {
        this(CloudDatabaseConfig.loadDefault());
    }

    public InventoryCloudSyncService(CloudDatabaseConfig config) {
        this(config, HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(config.timeoutSeconds()))
                .build());
    }

    public InventoryCloudSyncService(CloudDatabaseConfig config, HttpClient httpClient) {
        this.config = Objects.requireNonNull(config, "CloudDatabaseConfig is required");
        this.httpClient = Objects.requireNonNull(httpClient, "HttpClient is required");
    }

    public CloudDatabaseConfig getConfig() {
        return config;
    }

    /**
     * Asynchronously pushes the registered {@link InventoryItem} to the cloud database.
     *
     * @param item the newly registered product item
     * @return future resolving to {@code true} if stored in the cloud database, or {@code false}
     *         if offline / queued locally for background sync
     */
    public CompletableFuture<Boolean> pushProductToCloud(InventoryItem item) {
        Objects.requireNonNull(item, "InventoryItem is required");
        return CompletableFuture.supplyAsync(() -> {
            if (tryDirectPostgresInsert(item)) {
                return true;
            }
            return tryFastApiPost(item);
        });
    }

    /**
     * Synchronously attempts to store the product in the cloud via HTTP POST to the FastAPI / PostgREST backend.
     */
    public boolean tryFastApiPost(InventoryItem item) {
        if (!config.isCloudConfigured()) {
            return false;
        }
        try {
            String baseUrl = config.apiBaseUrl();
            String endpoint = baseUrl.endsWith("/") ? baseUrl + "products" : baseUrl + "/products";
            String payload = toJsonPayload(item);

            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(config.timeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));

            if (!config.apiKey().isBlank()) {
                reqBuilder.header("Authorization", "Bearer " + config.apiKey());
                reqBuilder.header("apikey", config.apiKey());
            }

            HttpResponse<String> response = httpClient.send(
                    reqBuilder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            int status = response.statusCode();
            return status >= 200 && status < 300;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * If a PostgreSQL JDBC driver is available at runtime and credentials are provided, inserts
     * directly into the PostgreSQL {@code products} table.
     */
    public boolean tryDirectPostgresInsert(InventoryItem item) {
        String jdbcUrl = config.postgresJdbcUrl();
        if (jdbcUrl.isBlank() || config.postgresPassword().isBlank()) {
            return false;
        }
        String sql = """
                INSERT INTO products (
                    product_id, sku, item_name, category, unit_label,
                    max_quantity, min_quantity, current_grn_qty,
                    unit_cost, unit_sale_price, branch_code
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (product_id) DO UPDATE SET
                    item_name = EXCLUDED.item_name,
                    category = EXCLUDED.category,
                    max_quantity = EXCLUDED.max_quantity,
                    min_quantity = EXCLUDED.min_quantity,
                    current_grn_qty = EXCLUDED.current_grn_qty,
                    unit_cost = EXCLUDED.unit_cost,
                    unit_sale_price = EXCLUDED.unit_sale_price,
                    updated_at = CURRENT_TIMESTAMP
                """;
        try (Connection conn = DriverManager.getConnection(
                jdbcUrl, config.postgresUser(), config.postgresPassword());
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, item.productId());
            ps.setString(2, item.sku());
            ps.setString(3, item.itemName());
            ps.setString(4, item.category());
            ps.setString(5, item.unitLabel());
            ps.setInt(6, item.maxQuantity());
            ps.setInt(7, item.minQuantity());
            ps.setInt(8, item.currentGrnQuantity());
            ps.setBigDecimal(9, item.unitCost());
            ps.setBigDecimal(10, item.unitSalePrice());
            ps.setString(11, item.branchCode());
            ps.executeUpdate();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static String toJsonPayload(InventoryItem item) {
        return """
                {
                  "product_id": "%s",
                  "sku": "%s",
                  "item_name": "%s",
                  "category": "%s",
                  "unit_label": "%s",
                  "max_quantity": %d,
                  "min_quantity": %d,
                  "current_grn_qty": %d,
                  "unit_cost": %s,
                  "unit_sale_price": %s,
                  "branch_code": "%s",
                  "created_at": "%s"
                }""".formatted(
                escapeJson(item.productId()),
                escapeJson(item.sku()),
                escapeJson(item.itemName()),
                escapeJson(item.category()),
                escapeJson(item.unitLabel()),
                item.maxQuantity(),
                item.minQuantity(),
                item.currentGrnQuantity(),
                item.unitCost().toPlainString(),
                item.unitSalePrice().toPlainString(),
                escapeJson(item.branchCode()),
                escapeJson(item.createdAt().toString())
        );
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
