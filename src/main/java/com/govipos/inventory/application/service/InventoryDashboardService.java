package com.govipos.inventory.application.service;

import com.govipos.inventory.application.port.InventorySessionPort;
import com.govipos.inventory.domain.model.InventoryAction;
import com.govipos.inventory.domain.model.WarehouseSummary;
import com.govipos.inventory.domain.port.InventorySummaryApiPort;
import com.govipos.inventory.infrastructure.api.InventorySummaryApiClient;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Application use-case service for loading warehouse batch summaries, formatting counters,
 * and handling primary inventory navigation actions (Add GRNs, Disposal, Low Count).
 */
public class InventoryDashboardService {

    private final InventorySummaryApiPort summaryApiPort;

    public InventoryDashboardService() {
        this(new InventorySummaryApiClient());
    }

    public InventoryDashboardService(InventorySummaryApiPort summaryApiPort) {
        this.summaryApiPort = Objects.requireNonNull(summaryApiPort, "Summary API port is required");
    }

    public CompletableFuture<WarehouseSummary> fetchWarehouseSummaryAsync() {
        return summaryApiPort.fetchWarehouseSummary()
                .thenApply(summary -> summary != null ? summary : WarehouseSummary.empty())
                .exceptionally(error -> WarehouseSummary.empty());
    }

    public WarehouseSummary loadWarehouseSummary(InventorySessionPort context) {
        Objects.requireNonNull(context, "Session context is required");
        WarehouseSummary summary = WarehouseSummary.empty();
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
