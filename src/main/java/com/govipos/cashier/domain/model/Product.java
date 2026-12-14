package com.govipos.cashier.domain.model;

import java.math.BigDecimal;

/**
 * Agro-retail product batch catalog entry (all monetary values in LKR).
 */
public record Product(
        String productId,
        String barcode,
        String batchNo,
        String name,
        String category,
        String unitLabel,
        BigDecimal unitPrice,
        boolean restricted,
        String schemeId
) {
    /**
     * Backwards-compatible constructor defaulting category to "Fertilizers".
     */
    public Product(
            String productId,
            String barcode,
            String batchNo,
            String name,
            String unitLabel,
            BigDecimal unitPrice,
            boolean restricted,
            String schemeId
    ) {
        this(productId, barcode, batchNo, name, "Fertilizers", unitLabel, unitPrice, restricted, schemeId);
    }
}
