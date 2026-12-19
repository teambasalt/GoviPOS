package com.govipos.inventory.domain.port;

import com.govipos.inventory.domain.model.Supplier;
import java.util.concurrent.CompletableFuture;

/**
 * Domain port for persisting a newly registered supplier via the backend API.
 */
public interface SupplierApiPort {

    CompletableFuture<Supplier> createSupplier(Supplier supplier);
}
