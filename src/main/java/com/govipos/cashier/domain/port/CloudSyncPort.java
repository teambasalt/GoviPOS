package com.govipos.cashier.domain.port;

import com.govipos.cashier.domain.model.RefundRequest;
import com.govipos.cashier.domain.model.SaleTransaction;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Domain port for background synchronization with the Python FastAPI + PostgreSQL cloud backend.
 */
public interface CloudSyncPort {

    CompletableFuture<Boolean> isOnline();

    CompletableFuture<Boolean> syncSingleSale(SaleTransaction sale);

    CompletableFuture<Integer> syncAllPendingSales(List<SaleTransaction> pendingSales);

    CompletableFuture<Boolean> submitRefundRequest(RefundRequest refundRequest);
}
