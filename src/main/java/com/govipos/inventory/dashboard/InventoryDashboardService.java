package com.govipos.inventory.dashboard;

import com.govipos.inventory.db.InventoryCloudSyncService;
import com.govipos.inventory.model.InventoryAction;
import com.govipos.inventory.model.InventoryBatch;
import com.govipos.inventory.model.InventoryItem;
import com.govipos.inventory.model.WarehouseSummary;
import com.govipos.inventory.shell.InventorySessionContext;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.text.NumberFormat;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Business logic for loading warehouse batch summaries, formatting counters,
 * registering new inventory items (with cloud database synchronization),
 * and handling primary inventory navigation actions (Add GRNs, Disposal, Low Count).
 */
public class InventoryDashboardService {

    private final InventoryBatchDao inventoryBatchDao;
    private final InventoryCloudSyncService cloudSyncService;

    public InventoryDashboardService(InventoryBatchDao inventoryBatchDao) {
        this(inventoryBatchDao, new InventoryCloudSyncService());
    }

    public InventoryDashboardService(
            InventoryBatchDao inventoryBatchDao,
            InventoryCloudSyncService cloudSyncService
    ) {
        this.inventoryBatchDao = Objects.requireNonNull(inventoryBatchDao);
        this.cloudSyncService = Objects.requireNonNull(cloudSyncService);
    }

    public WarehouseSummary loadWarehouseSummary(InventorySessionContext context) {
        Objects.requireNonNull(context, "Session context is required");
        WarehouseSummary summary = WarehouseSummary.defaultSummary();
        try {
            summary = inventoryBatchDao.findSummaryByBranch(context.getBranchName())
                    .orElse(WarehouseSummary.defaultSummary());
        } catch (SQLException ignored) {
            // Fall back to default summary if database is not initialized
        }
        context.applySummary(summary);
        return summary;
    }

    public void updateWarehouseSummary(InventorySessionContext context, WarehouseSummary summary) throws SQLException {
        Objects.requireNonNull(context, "Session context is required");
        Objects.requireNonNull(summary, "Warehouse summary is required");
        inventoryBatchDao.saveSummary(context.getBranchName(), summary);
        context.applySummary(summary);
    }

    public void selectAction(InventorySessionContext context, InventoryAction action) {
        Objects.requireNonNull(context, "Session context is required");
        Objects.requireNonNull(action, "Inventory action is required");
        context.setCurrentAction(action);
    }

    /**
     * Validates, persists locally, and pushes a new inventory item to the cloud PostgreSQL database.
     */
    public CompletableFuture<InventoryItem> registerNewItem(
            InventorySessionContext context,
            String itemName,
            String category,
            int maxQuantity,
            int minQuantity,
            int currentGrnQuantity,
            BigDecimal unitCost,
            BigDecimal unitSalePrice
    ) throws SQLException {
        return registerNewItem(
                context,
                itemName,
                null,
                category,
                maxQuantity,
                minQuantity,
                currentGrnQuantity,
                unitCost,
                unitSalePrice
        );
    }

    /**
     * Validates, persists locally, and pushes a new inventory item with an explicit SKU
     * to the cloud PostgreSQL database.
     */
    public CompletableFuture<InventoryItem> registerNewItem(
            InventorySessionContext context,
            String itemName,
            String customSku,
            String category,
            int maxQuantity,
            int minQuantity,
            int currentGrnQuantity,
            BigDecimal unitCost,
            BigDecimal unitSalePrice
    ) throws SQLException {
        Objects.requireNonNull(context, "Session context is required");
        if (itemName == null || itemName.isBlank()) {
            throw new IllegalArgumentException("Item Name is required.");
        }
        if (customSku != null && customSku.isBlank()) {
            throw new IllegalArgumentException("SKU is required.");
        }
        if (category == null || category.isBlank()) {
            throw new IllegalArgumentException("Primary Category Classification is required.");
        }
        if (maxQuantity < 0 || minQuantity < 0 || currentGrnQuantity < 0) {
            throw new IllegalArgumentException("Quantities must be zero or positive.");
        }
        if (maxQuantity < minQuantity) {
            throw new IllegalArgumentException("Maximum Quantity must be greater than or equal to Minimum Quantity.");
        }
        if (unitCost == null || unitCost.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Unit Cost must be zero or positive.");
        }
        if (unitSalePrice == null || unitSalePrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Unit Sale Price must be zero or positive.");
        }

        String shortUuid = UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        String productId = "PRD-" + shortUuid;
        String sku = (customSku != null && !customSku.isBlank())
                ? customSku.trim()
                : generateSku(category, shortUuid);

        InventoryItem newItem = new InventoryItem(
                productId,
                sku,
                itemName.trim(),
                category.trim(),
                "Units",
                maxQuantity,
                minQuantity,
                currentGrnQuantity,
                unitCost,
                unitSalePrice,
                context.getBranchName(),
                InventoryItem.SyncStatus.PENDING,
                Instant.now()
        );

        inventoryBatchDao.saveItem(newItem);

        String batchNo = "BAT-" + shortUuid;
        InventoryBatch initialBatch = new InventoryBatch(
                batchNo,
                productId,
                newItem.itemName(),
                currentGrnQuantity,
                minQuantity,
                null,
                InventoryBatch.BatchStatus.ACTIVE
        );
        inventoryBatchDao.saveBatch(initialBatch);

        int updatedActive = context.getActiveBatchesCount() + 1;
        int updatedLow = context.getLowCountAlerts() + (initialBatch.isLowCount() ? 1 : 0);
        WarehouseSummary updatedSummary = new WarehouseSummary(
                updatedActive,
                updatedLow,
                context.getExpiredBatchesCount(),
                updatedLow > 0
        );
        updateWarehouseSummary(context, updatedSummary);

        return cloudSyncService.pushProductToCloud(newItem)
                .thenApply(synced -> {
                    InventoryItem.SyncStatus finalStatus = Boolean.TRUE.equals(synced)
                            ? InventoryItem.SyncStatus.SYNCED
                            : InventoryItem.SyncStatus.PENDING;
                    try {
                        inventoryBatchDao.updateItemSyncStatus(productId, finalStatus);
                    } catch (SQLException ignored) {
                        // Keep initial local status if update fails
                    }
                    return newItem.withSyncStatus(finalStatus);
                });
    }

    public static String generateSku(String category, String suffix) {
        String prefix = "AGR";
        if (category != null) {
            String lower = category.toLowerCase(Locale.ROOT);
            if (lower.contains("fertilizer")) {
                prefix = "FRT";
            } else if (lower.contains("crop") || lower.contains("agrochemical")) {
                prefix = "CRP";
            } else if (lower.contains("seed")) {
                prefix = "SED";
            } else if (lower.contains("organic")) {
                prefix = "ORG";
            }
        }
        return "SKU-" + prefix + "-" + suffix;
    }

    public static String formatCount(int count) {
        return NumberFormat.getIntegerInstance(Locale.US).format(count);
    }
}
