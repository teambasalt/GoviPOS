package com.govipos.inventory.application.service;

import com.govipos.inventory.domain.model.Category;
import com.govipos.inventory.domain.model.Product;
import com.govipos.inventory.domain.port.ProductApiPort;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Application use-case service for validating and registering a new central inventory item.
 */
public class AddItemService {

    public static final List<String> ALLOWED_UNITS = List.of("kg", "litre", "packet");
    private static final Set<String> ALLOWED_UNIT_SET = Set.of("kg", "litre", "packet");

    private final ProductApiPort productApiPort;

    public AddItemService(ProductApiPort productApiPort) {
        this.productApiPort = Objects.requireNonNull(productApiPort, "ProductApiPort is required");
    }

    public CompletableFuture<List<Category>> loadCategories() {
        return productApiPort.getCategories();
    }

    public static String validateName(String rawName) {
        String cleaned = rawName == null ? "" : rawName.trim();
        if (cleaned.isEmpty()) {
            return "Item Name is required.";
        }
        if (cleaned.length() > 150) {
            return "Item Name must be 150 characters or fewer.";
        }
        return null;
    }

    public static String validateCategory(Category category) {
        if (category == null || category.id() <= 0) {
            return "Please select a category.";
        }
        return null;
    }

    public static String validateUnit(String unit) {
        String cleaned = unit == null ? "" : unit.trim().toLowerCase();
        if (!ALLOWED_UNIT_SET.contains(cleaned)) {
            return "Please select a valid unit (kg, litre, or packet).";
        }
        return null;
    }

    public static String validateMinQuantity(String rawMinQty) {
        BigDecimal value = parseDecimal(rawMinQty);
        if (value == null) {
            return "Minimum Quantity must be a valid number.";
        }
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            return "Minimum Quantity must be 0 or greater.";
        }
        return null;
    }

    public static String validateMaxQuantity(String rawMaxQty, String rawMinQty) {
        BigDecimal maxVal = parseDecimal(rawMaxQty);
        if (maxVal == null) {
            return "Maximum Quantity must be a valid number.";
        }
        BigDecimal minVal = parseDecimal(rawMinQty);
        if (minVal != null && maxVal.compareTo(minVal) <= 0) {
            return "Maximum Quantity must be greater than Minimum Quantity.";
        }
        if (minVal == null && maxVal.compareTo(BigDecimal.ZERO) <= 0) {
            return "Maximum Quantity must be greater than 0.";
        }
        return null;
    }

    public static String validateCostPrice(String rawCostPrice) {
        BigDecimal value = parseDecimal(rawCostPrice);
        if (value == null) {
            return "Cost Price must be a valid number.";
        }
        if (value.compareTo(BigDecimal.ZERO) <= 0) {
            return "Cost Price must be greater than 0.";
        }
        return null;
    }

    public static String validateSalePrice(String rawSalePrice) {
        BigDecimal value = parseDecimal(rawSalePrice);
        if (value == null) {
            return "Sale Price must be a valid number.";
        }
        if (value.compareTo(BigDecimal.ZERO) <= 0) {
            return "Sale Price must be greater than 0.";
        }
        return null;
    }

    public static boolean isSalePriceLowerThanCost(String rawCostPrice, String rawSalePrice) {
        BigDecimal cost = parseDecimal(rawCostPrice);
        BigDecimal sale = parseDecimal(rawSalePrice);
        return cost != null && sale != null && sale.compareTo(cost) < 0;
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

    public CompletableFuture<Product> registerItem(
            String rawName,
            Category category,
            String unit,
            String rawMinQty,
            String rawMaxQty,
            String rawCostPrice,
            String rawSalePrice
    ) {
        String nameErr = validateName(rawName);
        if (nameErr != null) {
            throw new IllegalArgumentException(nameErr);
        }
        String catErr = validateCategory(category);
        if (catErr != null) {
            throw new IllegalArgumentException(catErr);
        }
        String unitErr = validateUnit(unit);
        if (unitErr != null) {
            throw new IllegalArgumentException(unitErr);
        }
        String minErr = validateMinQuantity(rawMinQty);
        if (minErr != null) {
            throw new IllegalArgumentException(minErr);
        }
        String maxErr = validateMaxQuantity(rawMaxQty, rawMinQty);
        if (maxErr != null) {
            throw new IllegalArgumentException(maxErr);
        }
        String costErr = validateCostPrice(rawCostPrice);
        if (costErr != null) {
            throw new IllegalArgumentException(costErr);
        }
        String saleErr = validateSalePrice(rawSalePrice);
        if (saleErr != null) {
            throw new IllegalArgumentException(saleErr);
        }

        Product product = new Product(
                rawName.trim(),
                category.id(),
                unit.trim().toLowerCase(),
                parseDecimal(rawMinQty),
                parseDecimal(rawMaxQty),
                parseDecimal(rawCostPrice),
                parseDecimal(rawSalePrice)
        );
        return productApiPort.createProduct(product);
    }
}
