package com.govipos.inventory.domain.model;

import java.time.LocalDate;

/**
 * Saved GRN summary returned by POST /grns.
 */
public record GrnResult(
        int id,
        String grnNo,
        int supplierId,
        String invoiceNo,
        LocalDate receivedDate
) {
}
