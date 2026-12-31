package com.govipos.inventory.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Request payload for editing batch metadata via PATCH /inventory/batches/{id}.
 */
public record BatchUpdateRequest(
        String batchNo,
        LocalDate mfgDate,
        LocalDate expiryDate,
        BigDecimal salePrice
) {
}
