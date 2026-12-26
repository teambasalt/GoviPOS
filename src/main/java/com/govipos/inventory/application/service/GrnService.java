package com.govipos.inventory.application.service;

import com.govipos.inventory.domain.model.GrnDraft;
import com.govipos.inventory.domain.model.GrnItem;
import com.govipos.inventory.domain.model.GrnResult;
import com.govipos.inventory.domain.model.ProductSummary;
import com.govipos.inventory.domain.model.Supplier;
import com.govipos.inventory.domain.port.GrnApiPort;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Application service for GRN validation, stock/margin calculations, and submission.
 */
public class GrnService {

    private final GrnApiPort grnApiPort;

    public GrnService(GrnApiPort grnApiPort) {
        this.grnApiPort = Objects.requireNonNull(grnApiPort, "GrnApiPort is required");
    }

    public CompletableFuture<List<Supplier>> loadSuppliers() {
        return grnApiPort.getSuppliers();
    }

    public CompletableFuture<List<ProductSummary>> loadActiveProducts() {
        return grnApiPort.getActiveProducts();
    }

    public static String validateSupplier(Supplier supplier) {
        if (supplier == null || supplier.id() == null || supplier.id() <= 0) {
            return "Please select a supplier.";
        }
        return null;
    }

    public static String validateInvoiceNo(String rawInvoiceNo) {
        String cleaned = rawInvoiceNo == null ? "" : rawInvoiceNo.trim();
        if (cleaned.isEmpty()) {
            return "Supplier Invoice No is required.";
        }
        if (cleaned.length() > 100) {
            return "Invoice No must be 100 characters or fewer.";
        }
        return null;
    }

    public static String validateReceivedDate(LocalDate receivedDate) {
        if (receivedDate == null) {
            return "Receiving Date is required.";
        }
        return null;
    }

    public static String validateProduct(ProductSummary product) {
        if (product == null || product.id() <= 0) {
            return "Please select an active product.";
        }
        return null;
    }

    public static String validateBatchNo(String rawBatchNo) {
        String cleaned = rawBatchNo == null ? "" : rawBatchNo.trim();
        if (cleaned.isEmpty()) {
            return "Batch Number is required.";
        }
        if (cleaned.length() > 100) {
            return "Batch Number must be 100 characters or fewer.";
        }
        return null;
    }

    public static String validatePositiveDecimal(String rawValue, String fieldLabel) {
        BigDecimal value = parseDecimal(rawValue);
        if (value == null) {
            return fieldLabel + " must be a valid number.";
        }
        if (value.compareTo(BigDecimal.ZERO) <= 0) {
            return fieldLabel + " must be greater than 0.";
        }
        return null;
    }

    public static String validateDates(LocalDate mfgDate, LocalDate expiryDate) {
        LocalDate today = LocalDate.now();
        if (mfgDate != null && mfgDate.isAfter(today)) {
            return "Manufacture date cannot be in the future.";
        }
        if (expiryDate != null && !expiryDate.isAfter(today)) {
            return "Cannot accept an expired item.";
        }
        if (mfgDate != null && expiryDate != null && !expiryDate.isAfter(mfgDate)) {
            return "Expiry date must be after manufacture date.";
        }
        return null;
    }

    public static BigDecimal calculateLineTotal(BigDecimal qty, BigDecimal cost) {
        if (qty == null || cost == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return qty.multiply(cost).setScale(2, RoundingMode.HALF_UP);
    }

    public static BigDecimal calculateMarkupPercent(BigDecimal cost, BigDecimal sale) {
        if (cost == null || sale == null || cost.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
        }
        return sale.subtract(cost)
                .multiply(new BigDecimal("100"))
                .divide(cost, 1, RoundingMode.HALF_UP);
    }

    public static BigDecimal calculateGrandTotal(List<GrnItem> items) {
        if (items == null || items.isEmpty()) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal total = BigDecimal.ZERO;
        for (GrnItem item : items) {
            total = total.add(item.lineTotal());
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    public static boolean isSaleLowerThanCost(BigDecimal cost, BigDecimal sale) {
        return cost != null && sale != null && sale.compareTo(cost) < 0;
    }

    public static boolean wouldExceedMaxQuantity(
            ProductSummary product,
            List<GrnItem> existingItems,
            BigDecimal newQty
    ) {
        if (product == null || product.maxQuantity() == null || newQty == null) {
            return false;
        }
        BigDecimal total = product.currentStock().add(newQty);
        if (existingItems != null) {
            for (GrnItem item : existingItems) {
                if (item.product().id() == product.id()) {
                    total = total.add(item.qtyReceived());
                }
            }
        }
        return total.compareTo(product.maxQuantity()) > 0;
    }

    public static BigDecimal parseDecimal(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public CompletableFuture<GrnResult> submitGrn(
            Supplier supplier,
            String rawInvoiceNo,
            LocalDate receivedDate,
            List<GrnItem> items
    ) {
        String supErr = validateSupplier(supplier);
        if (supErr != null) {
            throw new IllegalArgumentException(supErr);
        }
        String invErr = validateInvoiceNo(rawInvoiceNo);
        if (invErr != null) {
            throw new IllegalArgumentException(invErr);
        }
        String dateErr = validateReceivedDate(receivedDate);
        if (dateErr != null) {
            throw new IllegalArgumentException(dateErr);
        }
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("Please add at least one item before submitting.");
        }
        GrnDraft draft = new GrnDraft(supplier.id(), rawInvoiceNo.trim(), receivedDate, items);
        return grnApiPort.submitGrn(draft);
    }
}
