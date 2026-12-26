package com.govipos.inventory.domain.port;

import com.govipos.inventory.domain.model.GrnDraft;
import com.govipos.inventory.domain.model.GrnResult;
import com.govipos.inventory.domain.model.ProductSummary;
import com.govipos.inventory.domain.model.Supplier;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Domain port for loading GRN reference data and submitting a GRN to the backend API.
 */
public interface GrnApiPort {

    CompletableFuture<List<Supplier>> getSuppliers();

    CompletableFuture<List<ProductSummary>> getActiveProducts();

    CompletableFuture<GrnResult> submitGrn(GrnDraft draft);
}
