package com.govipos.inventory.domain.model;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Domain model representing a central product item in GoviPOS.
 */
public record Product(
        Integer id,
        String name,
        int categoryId,
        String unit,
        BigDecimal minQuantity,
        BigDecimal maxQuantity,
        BigDecimal costPrice,
        BigDecimal salePrice,
        String status
) {

    public Product(
            String name,
            int categoryId,
            String unit,
            BigDecimal minQuantity,
            BigDecimal maxQuantity,
            BigDecimal costPrice,
            BigDecimal salePrice
    ) {
        this(null, name, categoryId, unit, minQuantity, maxQuantity, costPrice, salePrice, "active");
    }

    public Product {
        Objects.requireNonNull(name, "Item name is required");
        Objects.requireNonNull(unit, "Unit is required");
        Objects.requireNonNull(minQuantity, "Minimum quantity is required");
        Objects.requireNonNull(maxQuantity, "Maximum quantity is required");
        Objects.requireNonNull(costPrice, "Cost price is required");
        Objects.requireNonNull(salePrice, "Sale price is required");
        if (status == null || status.isBlank()) {
            status = "active";
        }
    }
}
