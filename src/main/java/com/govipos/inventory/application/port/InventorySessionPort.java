package com.govipos.inventory.application.port;

import com.govipos.inventory.domain.model.InventoryAction;
import com.govipos.inventory.domain.model.WarehouseSummary;

/**
 * Application port abstracting inventory UI session state from presentation frameworks.
 */
public interface InventorySessionPort {

    String getBranchName();

    int getActiveBatchesCount();

    int getLowCountAlerts();

    int getExpiredBatchesCount();

    void setCurrentAction(InventoryAction action);

    void applySummary(WarehouseSummary summary);
}
