package com.govipos.inventory.domain.model;

/**
 * Summary counts for the All Product Details dark-green header card.
 */
public record ProductDetailsSummary(
        int totalBatches,
        int lowStockBatches,
        int expiredBatches
) {
}
