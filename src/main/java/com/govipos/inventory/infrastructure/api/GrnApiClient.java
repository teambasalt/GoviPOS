package com.govipos.inventory.infrastructure.api;

import com.govipos.inventory.domain.model.GrnDraft;
import com.govipos.inventory.domain.model.GrnItem;
import com.govipos.inventory.domain.model.GrnResult;
import com.govipos.inventory.domain.model.ProductSummary;
import com.govipos.inventory.domain.model.Supplier;
import com.govipos.inventory.domain.port.GrnApiPort;
import java.io.IOException;
import java.math.BigDecimal;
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
 * HTTP client adapter calling /suppliers, /products, and POST /grns on the GoviPOS FastAPI backend.
 */
public class GrnApiClient implements GrnApiPort {

    private static final String DEFAULT_BASE_URL = "http://localhost:8000";
    private static final Pattern SUPPLIER_PATTERN = Pattern.compile(
            "\\{\\s*\"id\"\\s*:\\s*(\\d+)\\s*,\\s*\"name\"\\s*:\\s*\"([^\"]*)\"\\s*,"
            + "\\s*\"address\"\\s*:\\s*\"([^\"]*)\"\\s*,\\s*\"contact_number\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern PRODUCT_PATTERN = Pattern.compile(
            "\\{\\s*\"id\"\\s*:\\s*(\\d+)\\s*,\\s*\"name\"\\s*:\\s*\"([^\"]*)\"\\s*,"
            + "\\s*\"category_id\"\\s*:\\s*\\d+\\s*,\\s*\"unit\"\\s*:\\s*\"([^\"]*)\"\\s*,"
            + "\\s*\"min_quantity\"\\s*:\\s*\"?([0-9.]+)\"?\\s*,\\s*\"max_quantity\"\\s*:\\s*\"?([0-9.]+)\"?\\s*,"
            + "\\s*\"cost_price\"\\s*:\\s*\"?([0-9.]+)\"?\\s*,\\s*\"sale_price\"\\s*:\\s*\"?([0-9.]+)\"?\\s*,"
            + "\\s*\"current_stock\"\\s*:\\s*\"?([0-9.]+)\"?");
    private static final Pattern ID_PATTERN = Pattern.compile("\"id\"\\s*:\\s*(\\d+)");
    private static final Pattern GRN_NO_PATTERN = Pattern.compile("\"grn_no\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern DETAIL_PATTERN = Pattern.compile("\"detail\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern MSG_PATTERN = Pattern.compile("\"msg\"\\s*:\\s*\"([^\"]+)\"");

    private final String baseUrl;
    private final HttpClient httpClient;

    public GrnApiClient() {
        this(resolveBaseUrl());
    }

    public GrnApiClient(String baseUrl) {
        this(baseUrl, HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build());
    }

    public GrnApiClient(String baseUrl, HttpClient httpClient) {
        String trimmed = baseUrl == null || baseUrl.isBlank() ? DEFAULT_BASE_URL : baseUrl.trim();
        this.baseUrl = trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
        this.httpClient = httpClient;
    }

    @Override
    public CompletableFuture<List<Supplier>> getSuppliers() {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/suppliers"))
                .timeout(Duration.ofSeconds(5))
                .header("Accept", "application/json")
                .GET()
                .build();

        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new IllegalStateException("Failed to load suppliers (" + response.statusCode() + ").");
                    }
                    String body = response.body() == null ? "" : response.body();
                    List<Supplier> suppliers = new ArrayList<>();
                    Matcher m = SUPPLIER_PATTERN.matcher(body);
                    while (m.find()) {
                        suppliers.add(new Supplier(
                                Integer.parseInt(m.group(1)),
                                unescapeJson(m.group(2)),
                                unescapeJson(m.group(3)),
                                unescapeJson(m.group(4))
                        ));
                    }
                    return suppliers;
                })
                .exceptionally(GrnApiClient::wrapNetworkError);
    }

    @Override
    public CompletableFuture<List<ProductSummary>> getActiveProducts() {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/products"))
                .timeout(Duration.ofSeconds(5))
                .header("Accept", "application/json")
                .GET()
                .build();

        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new IllegalStateException("Failed to load products (" + response.statusCode() + ").");
                    }
                    String body = response.body() == null ? "" : response.body();
                    List<ProductSummary> products = new ArrayList<>();
                    Matcher m = PRODUCT_PATTERN.matcher(body);
                    while (m.find()) {
                        products.add(new ProductSummary(
                                Integer.parseInt(m.group(1)),
                                unescapeJson(m.group(2)),
                                unescapeJson(m.group(3)),
                                new BigDecimal(m.group(4)),
                                new BigDecimal(m.group(5)),
                                new BigDecimal(m.group(6)),
                                new BigDecimal(m.group(7)),
                                new BigDecimal(m.group(8))
                        ));
                    }
                    return products;
                })
                .exceptionally(GrnApiClient::wrapNetworkError);
    }

    @Override
    public CompletableFuture<GrnResult> submitGrn(GrnDraft draft) {
        StringBuilder itemsJson = new StringBuilder("[");
        for (int i = 0; i < draft.items().size(); i++) {
            GrnItem item = draft.items().get(i);
            if (i > 0) {
                itemsJson.append(",");
            }
            itemsJson.append("""
                    {
                      "product_id": %d,
                      "batch_no": "%s",
                      "mfg_date": %s,
                      "expiry_date": %s,
                      "qty_received": %s,
                      "cost_price": %s,
                      "sale_price": %s
                    }""".formatted(
                    item.product().id(),
                    escapeJson(item.batchNo()),
                    item.mfgDate() == null ? "null" : "\"" + item.mfgDate() + "\"",
                    item.expiryDate() == null ? "null" : "\"" + item.expiryDate() + "\"",
                    item.qtyReceived().toPlainString(),
                    item.costPrice().toPlainString(),
                    item.salePrice().toPlainString()
            ));
        }
        itemsJson.append("]");

        String jsonBody = """
                {
                  "supplier_id": %d,
                  "invoice_no": "%s",
                  "received_date": "%s",
                  "items": %s
                }""".formatted(
                draft.supplierId(),
                escapeJson(draft.invoiceNo()),
                draft.receivedDate().toString(),
                itemsJson
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/grns"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();

        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    int status = response.statusCode();
                    String body = response.body() == null ? "" : response.body();
                    if (status == 201 || (status >= 200 && status < 300)) {
                        Integer id = extractInt(ID_PATTERN, body);
                        String grnNo = extractString(GRN_NO_PATTERN, body);
                        return new GrnResult(
                                id != null ? id : 0,
                                grnNo != null ? grnNo : "GRN-SAVED",
                                draft.supplierId(),
                                draft.invoiceNo(),
                                draft.receivedDate()
                        );
                    }
                    if (status == 409) {
                        String detail = extractString(DETAIL_PATTERN, body);
                        throw new IllegalStateException(
                                detail != null ? detail : "Duplicate supplier invoice number.");
                    }
                    if (status == 422) {
                        String msg = extractString(MSG_PATTERN, body);
                        if (msg == null) {
                            msg = extractString(DETAIL_PATTERN, body);
                        }
                        throw new IllegalArgumentException(
                                msg != null ? msg : "Invalid GRN details. Please check all fields.");
                    }
                    String detail = extractString(DETAIL_PATTERN, body);
                    throw new IllegalStateException(
                            detail != null ? detail : "Server error (" + status + "). Could not save GRN.");
                })
                .exceptionally(GrnApiClient::wrapNetworkError);
    }

    private static <T> T wrapNetworkError(Throwable error) {
        Throwable cause = error.getCause() != null ? error.getCause() : error;
        if (cause instanceof IOException) {
            throw new IllegalStateException("Cannot reach backend server");
        }
        if (cause instanceof RuntimeException re) {
            throw re;
        }
        throw new IllegalStateException("Cannot reach backend server", cause);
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

    private static String unescapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\\"", "\"").replace("\\\\", "\\");
    }
}
