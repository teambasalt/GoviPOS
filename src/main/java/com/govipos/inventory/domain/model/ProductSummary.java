package com.govipos.inventory.domain.model;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Active central product summary with current branch stock (SUM of batches.qty_remaining).
 */
public record ProductSummary(
        int id,
        String name,
        String unit,
        BigDecimal minQuantity,
        BigDecimal maxQuantity,
        BigDecimal costPrice,
        BigDecimal salePrice,
        BigDecimal currentStock
) {

    public ProductSummary {
        Objects.requireNonNull(name, "Product name is required");
        Objects.requireNonNull(unit, "Unit is required");
        if (currentStock == null) {
            currentStock = BigDecimal.ZERO;
        }
    }

    @Override
    public String toString() {
        return name + " (" + unit + ")";
    }
}
