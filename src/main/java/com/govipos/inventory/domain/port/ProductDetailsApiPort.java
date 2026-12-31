package com.govipos.inventory.domain.port;

import com.govipos.inventory.domain.model.BatchPageResult;
import com.govipos.inventory.domain.model.BatchUpdateRequest;
import com.govipos.inventory.domain.model.Category;
import com.govipos.inventory.domain.model.ProductDetailsSummary;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Port for querying and updating active inventory batches from the backend.
 */
public interface ProductDetailsApiPort {

    CompletableFuture<ProductDetailsSummary> getSummary();

    CompletableFuture<BatchPageResult> getBatches(
            String search,
            Integer categoryId,
            String stockFilter,
            int page,
            int pageSize
    );

    CompletableFuture<List<Category>> getCategories();

    CompletableFuture<Void> updateBatch(int batchId, BatchUpdateRequest request);
}
