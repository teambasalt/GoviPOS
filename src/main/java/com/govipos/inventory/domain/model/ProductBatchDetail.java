package com.govipos.inventory.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Active batch row displayed in the All Product Details screen and Edit Batch dialog.
 */
public record ProductBatchDetail(
        int id,
        String batchNo,
        String itemName,
        String category,
        int categoryId,
        BigDecimal qtyReceived,
        BigDecimal qtyRemaining,
        String unit,
        BigDecimal minQuantity,
        LocalDate mfgDate,
        LocalDate expiryDate,
        BigDecimal costPrice,
        BigDecimal salePrice,
        boolean lowStock
) {
}
