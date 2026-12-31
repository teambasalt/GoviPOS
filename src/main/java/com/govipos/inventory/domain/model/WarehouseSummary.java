package com.govipos.inventory.domain.model;

/**
 * Quick warehouse summary counts displayed in the stat ribbon.
 */
public record WarehouseSummary(
        int activeBatches,
        int lowCountAlerts,
        int expiredBatches,
        boolean needsPurchaseOrder
) {
    public static WarehouseSummary empty() {
        return new WarehouseSummary(0, 0, 0, false);
    }
}
