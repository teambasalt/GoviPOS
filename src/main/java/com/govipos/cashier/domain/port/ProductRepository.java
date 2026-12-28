package com.govipos.cashier.domain.port;

import com.govipos.cashier.domain.model.Product;
import java.util.List;
import java.util.Optional;

/**
 * Domain repository port for product lookup and unit price retrieval during cashier checkout.
 */
public interface ProductRepository {

    Optional<Product> findById(String productId);

    Optional<Product> findByBatchNo(String batchNo);

    Optional<Product> findByBarcode(String barcode);

    Optional<Product> findByBarcodeOrBatchNo(String code);

    List<Product> searchByNameOrCode(String query);

    int getAvailableStock(String productId);

    List<Product> findAll();

    void saveProduct(Product product);
}
