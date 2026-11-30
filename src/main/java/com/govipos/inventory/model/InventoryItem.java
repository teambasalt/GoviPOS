package com.govipos.inventory.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Domain model representing a newly registered agro-retail inventory product item.
 */
public record InventoryItem(
        String productId,
        String sku,
        String itemName,
        String category,
        String unitLabel,
        int maxQuantity,
        int minQuantity,
        int currentGrnQuantity,
        BigDecimal unitCost,
        BigDecimal unitSalePrice,
        String branchCode,
        SyncStatus syncStatus,
        Instant createdAt
) {

    public enum SyncStatus {
        PENDING,
        SYNCED,
        FAILED
    }

    public InventoryItem {
        Objects.requireNonNull(productId, "Product ID is required");
        Objects.requireNonNull(sku, "SKU is required");
        Objects.requireNonNull(itemName, "Item name is required");
        Objects.requireNonNull(category, "Category is required");
        unitLabel = (unitLabel == null || unitLabel.isBlank()) ? "Units" : unitLabel;
        Objects.requireNonNull(unitCost, "Unit cost is required");
        Objects.requireNonNull(unitSalePrice, "Unit sale price is required");
        branchCode = (branchCode == null || branchCode.isBlank()) ? "Piliyandala #01" : branchCode;
        syncStatus = syncStatus == null ? SyncStatus.PENDING : syncStatus;
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }

    public InventoryItem withSyncStatus(SyncStatus newStatus) {
        return new InventoryItem(
                productId,
                sku,
                itemName,
                category,
                unitLabel,
                maxQuantity,
                minQuantity,
                currentGrnQuantity,
                unitCost,
                unitSalePrice,
                branchCode,
                newStatus,
                createdAt
        );
    }
}
