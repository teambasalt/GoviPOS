package com.govipos.cashier.infrastructure.sync;

import com.govipos.cashier.domain.model.RefundRequest;
import com.govipos.cashier.domain.model.SaleTransaction;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Stub contract for background synchronization with the Python FastAPI + PostgreSQL cloud backend.
 */
import com.govipos.cashier.domain.port.CloudSyncPort;

public interface CloudSyncService extends CloudSyncPort {

    CompletableFuture<Boolean> isOnline();

    CompletableFuture<Boolean> syncSingleSale(SaleTransaction sale);

    CompletableFuture<Integer> syncAllPendingSales(List<SaleTransaction> pendingSales);

    CompletableFuture<Boolean> submitRefundRequest(RefundRequest refundRequest);
}
