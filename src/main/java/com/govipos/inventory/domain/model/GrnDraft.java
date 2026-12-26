package com.govipos.inventory.domain.model;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Draft payload for submitting a Goods Received Note (GRN).
 */
public record GrnDraft(
        int supplierId,
        String invoiceNo,
        LocalDate receivedDate,
        List<GrnItem> items
) {

    public GrnDraft {
        Objects.requireNonNull(invoiceNo, "Invoice number is required");
        Objects.requireNonNull(receivedDate, "Received date is required");
        Objects.requireNonNull(items, "Items list is required");
        items = List.copyOf(items);
    }
}
