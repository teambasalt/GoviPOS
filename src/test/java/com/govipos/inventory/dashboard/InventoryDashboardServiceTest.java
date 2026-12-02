package com.govipos.inventory.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.inventory.db.CloudDatabaseConfig;
import com.govipos.inventory.db.InventoryCloudSyncService;
import com.govipos.inventory.db.InventoryDatabaseManager;
import com.govipos.inventory.model.InventoryAction;
import com.govipos.inventory.model.InventoryBatch;
import com.govipos.inventory.model.InventoryBatch.BatchStatus;
import com.govipos.inventory.model.InventoryItem;
import com.govipos.inventory.model.WarehouseSummary;
import com.govipos.inventory.shell.InventorySessionContext;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InventoryDashboardServiceTest {

    @TempDir
    Path tempDir;

    private InventoryBatchDao inventoryBatchDao;
    private InventoryDashboardService dashboardService;

    @BeforeEach
    void setUp() throws Exception {
        String dbUrl = "jdbc:sqlite:" + tempDir.resolve("test_inventory.db");
        InventoryDatabaseManager dbManager = new InventoryDatabaseManager(dbUrl, null);
        dbManager.runMigrations();
        inventoryBatchDao = new InventoryBatchDao(dbManager);
        dashboardService = new InventoryDashboardService(inventoryBatchDao);
    }

    @Test
    void loadsDefaultWarehouseSummaryAndUpdatesSessionContext() throws Exception {
        InventorySessionContext context = new InventorySessionContext();
        WarehouseSummary summary = dashboardService.loadWarehouseSummary(context);

        assertEquals(1420, summary.activeBatches());
        assertEquals(3, summary.lowCountAlerts());
        assertEquals(2, summary.expiredBatches());
        assertTrue(summary.needsPurchaseOrder());

        assertEquals("1,420", InventoryDashboardService.formatCount(context.getActiveBatchesCount()));
        assertEquals("3", InventoryDashboardService.formatCount(context.getLowCountAlerts()));
        assertEquals("2", InventoryDashboardService.formatCount(context.getExpiredBatchesCount()));

        WarehouseSummary updated = new WarehouseSummary(1500, 0, 1, false);
        dashboardService.updateWarehouseSummary(context, updated);
        assertEquals(1500, context.getActiveBatchesCount());
        assertEquals(0, context.getLowCountAlerts());
        assertEquals(1, context.getExpiredBatchesCount());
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
        inventoryBatchDao.saveBatch(lowBatch);
        assertTrue(lowBatch.isLowCount());
        assertFalse(lowBatch.isExpired(LocalDate.of(2026, 11, 25)));
    }

    @Test
    void registersNewItemAndSyncsToCloudDatabase() throws Exception {
        InventoryCloudSyncService stubCloudService = new InventoryCloudSyncService(
                new CloudDatabaseConfig("http://localhost:8000/api/v1", "test-key", "", "", "", 2)
        ) {
            @Override
            public CompletableFuture<Boolean> pushProductToCloud(InventoryItem item) {
                return CompletableFuture.completedFuture(true);
            }
        };

        InventoryDashboardService serviceWithCloud =
                new InventoryDashboardService(inventoryBatchDao, stubCloudService);
        InventorySessionContext context = new InventorySessionContext();

        InventoryItem saved = serviceWithCloud.registerNewItem(
                context,
                "Bio-Chelated Micronutrient Zinc 20% WP",
                AddNewItemController.CAT_FERTILIZER,
                500,
                20,
                60,
                new BigDecimal("3600.00"),
                new BigDecimal("4250.00")
        ).join();

        assertNotNull(saved);
        assertEquals("Bio-Chelated Micronutrient Zinc 20% WP", saved.itemName());
        assertEquals(AddNewItemController.CAT_FERTILIZER, saved.category());
        assertEquals(500, saved.maxQuantity());
        assertEquals(20, saved.minQuantity());
        assertEquals(60, saved.currentGrnQuantity());
        assertEquals(new BigDecimal("3600.00"), saved.unitCost());
        assertEquals(new BigDecimal("4250.00"), saved.unitSalePrice());
        assertEquals(InventoryItem.SyncStatus.SYNCED, saved.syncStatus());
        assertTrue(saved.sku().startsWith("SKU-FRT-"));

        InventoryItem fromDb = inventoryBatchDao.findItemById(saved.productId()).orElseThrow();
        assertEquals(InventoryItem.SyncStatus.SYNCED, fromDb.syncStatus());
        assertEquals(1421, context.getActiveBatchesCount());

        String json = InventoryCloudSyncService.toJsonPayload(saved);
        assertTrue(json.contains("\"item_name\": \"Bio-Chelated Micronutrient Zinc 20% WP\""));
        assertTrue(json.contains("\"unit_sale_price\": 4250.00"));

        assertThrows(IllegalArgumentException.class, () ->
                serviceWithCloud.registerNewItem(
                        context,
                        "Invalid Threshold Item",
                        AddNewItemController.CAT_SEEDS,
                        10,
                        50,
                        20,
                        new BigDecimal("100.00"),
                        new BigDecimal("150.00")
                ));
    }
}
