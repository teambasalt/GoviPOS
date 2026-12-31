package com.govipos.inventory.domain.model;

import java.util.List;

/**
 * Paginated response for the All Product Details table.
 */
public record BatchPageResult(
        List<ProductBatchDetail> items,
        int total,
        int page,
        int pageSize
) {
}
