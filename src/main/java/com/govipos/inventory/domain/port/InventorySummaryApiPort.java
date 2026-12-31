package com.govipos.inventory.domain.port;

import com.govipos.inventory.domain.model.WarehouseSummary;
import java.util.concurrent.CompletableFuture;

/**
 * Port for fetching live warehouse batch summary counts from the backend database.
 */
public interface InventorySummaryApiPort {

    CompletableFuture<WarehouseSummary> fetchWarehouseSummary();
}
