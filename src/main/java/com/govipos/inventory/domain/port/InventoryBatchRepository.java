package com.govipos.inventory.domain.port;

import com.govipos.inventory.domain.model.InventoryBatch;
import com.govipos.inventory.domain.model.WarehouseSummary;
import java.util.Optional;

/**
 * Domain repository port for warehouse summary and inventory batch persistence.
 */
public interface InventoryBatchRepository {

    Optional<WarehouseSummary> findSummaryByBranch(String branchCode);

    void saveSummary(String branchCode, WarehouseSummary summary);

    void saveBatch(InventoryBatch batch);
}
