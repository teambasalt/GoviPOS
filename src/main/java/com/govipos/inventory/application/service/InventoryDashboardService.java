package com.govipos.inventory.application.service;

import com.govipos.inventory.application.port.InventorySessionPort;
import com.govipos.inventory.domain.model.InventoryAction;
import com.govipos.inventory.domain.model.WarehouseSummary;
import com.govipos.inventory.domain.port.InventoryBatchRepository;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Objects;

/**
 * Application use-case service for loading warehouse batch summaries, formatting counters,
 * and handling primary inventory navigation actions (Add GRNs, Disposal, Low Count).
 */
public class InventoryDashboardService {

    private final InventoryBatchRepository inventoryBatchRepository;

    public InventoryDashboardService(InventoryBatchRepository inventoryBatchRepository) {
        this.inventoryBatchRepository = Objects.requireNonNull(inventoryBatchRepository);
    }

    public WarehouseSummary loadWarehouseSummary(InventorySessionPort context) {
        Objects.requireNonNull(context, "Session context is required");
        WarehouseSummary summary = WarehouseSummary.defaultSummary();
        try {
            summary = inventoryBatchRepository.findSummaryByBranch(context.getBranchName())
                    .orElse(WarehouseSummary.defaultSummary());
        } catch (RuntimeException ignored) {
            // Fall back to default summary if database is not initialized
        }
        context.applySummary(summary);
        return summary;
    }

    public void updateWarehouseSummary(InventorySessionPort context, WarehouseSummary summary) {
        Objects.requireNonNull(context, "Session context is required");
        Objects.requireNonNull(summary, "Warehouse summary is required");
        inventoryBatchRepository.saveSummary(context.getBranchName(), summary);
        context.applySummary(summary);
    }

    public void selectAction(InventorySessionPort context, InventoryAction action) {
        Objects.requireNonNull(context, "Session context is required");
        Objects.requireNonNull(action, "Inventory action is required");
        context.setCurrentAction(action);
    }

    public static String formatCount(int count) {
        return NumberFormat.getIntegerInstance(Locale.US).format(count);
    }
}
