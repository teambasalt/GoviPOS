package com.govipos.inventory.application.service;

import com.govipos.inventory.application.port.InventorySessionPort;
import com.govipos.inventory.domain.model.InventoryAction;
import com.govipos.inventory.domain.model.WarehouseSummary;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Objects;

/**
 * Application use-case service for loading warehouse batch summaries, formatting counters,
 * and handling primary inventory navigation actions (Add GRNs, Disposal, Low Count).
 */
public class InventoryDashboardService {

    public InventoryDashboardService() {
    }

    public WarehouseSummary loadWarehouseSummary(InventorySessionPort context) {
        Objects.requireNonNull(context, "Session context is required");
        WarehouseSummary summary = WarehouseSummary.defaultSummary();
        context.applySummary(summary);
        return summary;
    }

    public void updateWarehouseSummary(InventorySessionPort context, WarehouseSummary summary) {
        Objects.requireNonNull(context, "Session context is required");
        Objects.requireNonNull(summary, "Warehouse summary is required");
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
