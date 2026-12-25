package com.govipos.inventory.domain.port;

import com.govipos.inventory.domain.model.Category;
import com.govipos.inventory.domain.model.Product;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Domain port for loading categories and persisting new products via the backend API.
 */
public interface ProductApiPort {

    CompletableFuture<List<Category>> getCategories();

    CompletableFuture<Product> createProduct(Product product);
}
