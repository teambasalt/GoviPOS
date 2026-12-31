package com.govipos.inventory.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.inventory.application.service.InventoryDashboardService;
import com.govipos.inventory.domain.model.InventoryAction;
import com.govipos.inventory.domain.model.InventoryBatch;
import com.govipos.inventory.domain.model.InventoryBatch.BatchStatus;
import com.govipos.inventory.domain.model.WarehouseSummary;
import com.govipos.inventory.infrastructure.api.InventorySummaryApiClient;
import com.govipos.inventory.infrastructure.api.InventorySummaryApiClient.BatchRecord;
import com.govipos.inventory.presentation.InventorySessionContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class InventoryDashboardServiceTest {

    private InventoryDashboardService dashboardService;

    @BeforeEach
    void setUp() {
        dashboardService = new InventoryDashboardService(
                () -> CompletableFuture.completedFuture(new WarehouseSummary(12, 2, 1, true))
        );
    }

    @Test
    void loadsEmptyInitialSummaryAndAppliesAsyncDatabaseSummary() throws Exception {
        InventorySessionContext context = new InventorySessionContext();
        WarehouseSummary initial = dashboardService.loadWarehouseSummary(context);

        assertEquals(0, initial.activeBatches());
        assertEquals(0, initial.lowCountAlerts());
        assertEquals(0, initial.expiredBatches());
        assertFalse(initial.needsPurchaseOrder());

        WarehouseSummary fetched = dashboardService.fetchWarehouseSummaryAsync().get();
        dashboardService.updateWarehouseSummary(context, fetched);

        assertEquals(12, context.getActiveBatchesCount());
        assertEquals(2, context.getLowCountAlerts());
        assertEquals(1, context.getExpiredBatchesCount());
        assertEquals("12", InventoryDashboardService.formatCount(context.getActiveBatchesCount()));
    }

    @Test
    void fallsBackToEmptySummaryWhenBackendFails() throws Exception {
        InventoryDashboardService failingService = new InventoryDashboardService(
                () -> CompletableFuture.failedFuture(new IllegalStateException("Backend offline"))
        );
        WarehouseSummary summary = failingService.fetchWarehouseSummaryAsync().get();
        assertEquals(0, summary.activeBatches());
        assertEquals(0, summary.lowCountAlerts());
        assertEquals(0, summary.expiredBatches());
        assertFalse(summary.needsPurchaseOrder());
    }

    @Test
    void computesActiveLowStockAndExpiredBatchCountsCorrectly() {
        LocalDate today = LocalDate.of(2026, 12, 30);
        Map<Integer, BigDecimal> minQuantities = Map.of(
                1, new BigDecimal("10"),
                2, new BigDecimal("20")
        );
        List<BatchRecord> batches = List.of(
                // Product 1: qty 5 < min 10 (low), expired yesterday
                new BatchRecord(1, new BigDecimal("5"), LocalDate.of(2026, 12, 29)),
                // Product 1: qty 10 == min 10 (not less than min), expires today (not passed)
                new BatchRecord(1, new BigDecimal("10"), LocalDate.of(2026, 12, 30)),
                // Product 2: qty 15 < min 20 (low), expires in future
                new BatchRecord(2, new BigDecimal("15"), LocalDate.of(2027, 3, 1)),
                // Product 2: qty 50 >= min 20 (ok), expires in future
                new BatchRecord(2, new BigDecimal("50"), LocalDate.of(2027, 6, 15))
        );

        WarehouseSummary summary = InventorySummaryApiClient.computeSummary(batches, minQuantities, today);
        assertEquals(4, summary.activeBatches());
        assertEquals(2, summary.lowCountAlerts());
        assertEquals(1, summary.expiredBatches());
        assertTrue(summary.needsPurchaseOrder());
    }

    @Test
    void switchesInventoryActionsAndEvaluatesBatchAlerts() throws Exception {
        InventorySessionContext context = new InventorySessionContext();
        assertEquals(InventoryAction.DASHBOARD, context.getCurrentAction());

        dashboardService.selectAction(context, InventoryAction.ADD_GRN);
        assertEquals(InventoryAction.ADD_GRN, context.getCurrentAction());

        dashboardService.selectAction(context, InventoryAction.DISPOSAL);
        assertEquals(InventoryAction.DISPOSAL, context.getCurrentAction());

        dashboardService.selectAction(context, InventoryAction.LOW_COUNT);
        assertEquals(InventoryAction.LOW_COUNT, context.getCurrentAction());

        InventoryBatch lowBatch = new InventoryBatch(
                "BATCH-101", "PROD-01", "Urea Fertilizer 50kg",
                4, 10, LocalDate.of(2027, 5, 1), BatchStatus.ACTIVE
        );
        assertTrue(lowBatch.isLowCount());
        assertFalse(lowBatch.isExpired(LocalDate.of(2026, 11, 25)));
    }
}
