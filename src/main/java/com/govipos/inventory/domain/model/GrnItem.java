package com.govipos.inventory.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Line item added to a Goods Received Note (GRN) before submission.
 */
public record GrnItem(
        ProductSummary product,
        String batchNo,
        LocalDate mfgDate,
        LocalDate expiryDate,
        BigDecimal qtyReceived,
        BigDecimal costPrice,
        BigDecimal salePrice
) {

    public GrnItem {
        Objects.requireNonNull(product, "Product is required");
        Objects.requireNonNull(batchNo, "Batch number is required");
        Objects.requireNonNull(qtyReceived, "Quantity is required");
        Objects.requireNonNull(costPrice, "Cost price is required");
        Objects.requireNonNull(salePrice, "Sale price is required");
    }

    public BigDecimal lineTotal() {
        return qtyReceived.multiply(costPrice).setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal markupPercent() {
        if (costPrice.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        return salePrice.subtract(costPrice)
                .multiply(new BigDecimal("100"))
                .divide(costPrice, 1, RoundingMode.HALF_UP);
    }
}
