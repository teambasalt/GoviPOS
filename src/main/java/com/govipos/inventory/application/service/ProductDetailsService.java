package com.govipos.inventory.application.service;

import com.govipos.inventory.domain.model.BatchPageResult;
import com.govipos.inventory.domain.model.BatchUpdateRequest;
import com.govipos.inventory.domain.model.Category;
import com.govipos.inventory.domain.model.ProductDetailsSummary;
import com.govipos.inventory.domain.port.ProductDetailsApiPort;
import com.govipos.inventory.infrastructure.api.ProductDetailsApiClient;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Application service for the All Product Details screen.
 */
public class ProductDetailsService {

    public static final int EXPIRING_SOON_DAYS = 30;
    public static final List<Integer> PAGE_SIZE_OPTIONS = List.of(12, 24, 48);
    public static final int DEFAULT_PAGE_SIZE = PAGE_SIZE_OPTIONS.get(0);
    public static final ZoneId STORE_ZONE = ZoneId.of("Asia/Colombo");

    private static final DateTimeFormatter DISPLAY_DATE_FMT =
            DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);

    public enum ExpiryStatus {
        NOT_APPLICABLE,
        EXPIRED,
        SOON,
        NORMAL
    }

    private final ProductDetailsApiPort apiPort;

    public ProductDetailsService() {
        this(new ProductDetailsApiClient());
    }

    public ProductDetailsService(ProductDetailsApiPort apiPort) {
        this.apiPort = Objects.requireNonNull(apiPort, "apiPort is required");
    }

    public CompletableFuture<ProductDetailsSummary> loadSummary() {
        return apiPort.getSummary();
    }

    public CompletableFuture<BatchPageResult> loadBatches(
            String search,
            Integer categoryId,
            String stockFilter,
            int page,
            int pageSize
    ) {
        return apiPort.getBatches(search, categoryId, stockFilter, page, pageSize);
    }

    public CompletableFuture<List<Category>> loadCategories() {
        return apiPort.getCategories();
    }

    public CompletableFuture<Void> updateBatch(int batchId, BatchUpdateRequest request) {
        String error = validateBatchUpdate(request);
        if (error != null) {
            return CompletableFuture.failedFuture(new IllegalArgumentException(error));
        }
        return apiPort.updateBatch(batchId, request);
    }

    public static String validateBatchUpdate(BatchUpdateRequest request) {
        if (request == null) {
            return "Batch update data is required.";
        }
        if (request.batchNo() == null || request.batchNo().isBlank()) {
            return "Batch number cannot be empty.";
        }
        if (request.salePrice() == null || request.salePrice().compareTo(BigDecimal.ZERO) < 0) {
            return "Sale price cannot be negative.";
        }
        if (request.mfgDate() != null && request.expiryDate() != null
                && !request.expiryDate().isAfter(request.mfgDate())) {
            return "Expiry date must be after manufacturing date.";
        }
        return null;
    }

    public static ExpiryStatus evaluateExpiryStatus(LocalDate expiryDate, LocalDate today) {
        if (expiryDate == null) {
            return ExpiryStatus.NOT_APPLICABLE;
        }
        if (expiryDate.isBefore(today)) {
            return ExpiryStatus.EXPIRED;
        }
        if (!expiryDate.isAfter(today.plusDays(EXPIRING_SOON_DAYS))) {
            return ExpiryStatus.SOON;
        }
        return ExpiryStatus.NORMAL;
    }

    public static String formatDisplayDate(LocalDate date) {
        if (date == null) {
            return "Not applicable";
        }
        return date.format(DISPLAY_DATE_FMT);
    }

    public static String formatQuantity(BigDecimal qty, String unit) {
        BigDecimal value = qty == null ? BigDecimal.ZERO : qty;
        String num = value.stripTrailingZeros().toPlainString();
        return unit == null || unit.isBlank() ? num : num + " " + unit;
    }
}
