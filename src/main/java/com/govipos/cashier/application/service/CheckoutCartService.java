package com.govipos.cashier.application.service;

import com.govipos.cashier.domain.model.CartItem;
import com.govipos.cashier.domain.model.CheckoutLineSummary;
import com.govipos.cashier.domain.model.Product;
import com.govipos.cashier.domain.model.SaleTransaction.TransactionMode;
import com.govipos.cashier.domain.model.Scheme;
import com.govipos.cashier.domain.port.ProductRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javafx.collections.ObservableList;

/**
 * Application service managing checkout cart items: product search by name/code,
 * adding products without duplicate batch rows, increasing/decreasing/setting
 * quantities with stock &amp; scheme limit validation, and removing items from checkout.
 *
 * <p>Inventory stock is validated here but never deducted until checkout completion.
 */
public class CheckoutCartService {

    private final ProductRepository productRepository;
    private final CheckoutCalculationService calculationService;

    public CheckoutCartService(
            ProductRepository productRepository,
            CheckoutCalculationService calculationService
    ) {
        this.productRepository = Objects.requireNonNull(productRepository, "ProductRepository is required");
        this.calculationService = Objects.requireNonNull(calculationService, "CheckoutCalculationService is required");
    }

    /**
     * Searches available products by name, batch number, barcode, or category.
     */
    public List<Product> searchProducts(String query) {
        return productRepository.searchByNameOrCode(query);
    }

    /**
     * Looks up a product by exact barcode or batch number.
     */
    public Optional<Product> findByCode(String barcodeOrBatchNo) {
        return productRepository.findByBarcodeOrBatchNo(barcodeOrBatchNo);
    }

    /**
     * Returns available inventory stock for the given product without modifying it.
     */
    public int getAvailableStock(Product product) {
        if (product == null) {
            return 0;
        }
        return productRepository.getAvailableStock(product.productId());
    }

    /**
     * Adds a product to the checkout cart (or increments the existing row if the same product
     * batch is already present), validating available stock and scheme quantity limits.
     */
    public CartItem addProduct(
            ObservableList<CartItem> cartItems,
            Product product,
            int quantityToAdd,
            List<Scheme> activeSchemes
    ) {
        Objects.requireNonNull(cartItems, "Cart items list is required");
        Objects.requireNonNull(product, "Product is required");
        if (quantityToAdd <= 0) {
            throw new IllegalArgumentException("Quantity to add must be greater than zero");
        }

        int existingIndex = findCartIndex(cartItems, product);
        int currentQty = existingIndex >= 0 ? cartItems.get(existingIndex).quantity() : 0;
        int targetQty = currentQty + quantityToAdd;

        return applyQuantityChange(cartItems, product, existingIndex, targetQty, activeSchemes);
    }

    /**
     * Updates an existing checkout row to a specific positive quantity, validating stock and schemes.
     */
    public CartItem updateQuantity(
            ObservableList<CartItem> cartItems,
            String productId,
            int newQuantity,
            List<Scheme> activeSchemes
    ) {
        Objects.requireNonNull(cartItems, "Cart items list is required");
        if (newQuantity <= 0) {
            throw new IllegalArgumentException("Quantity must be at least 1");
        }
        int index = findCartIndexByProductId(cartItems, productId);
        if (index < 0) {
            throw new IllegalArgumentException("Product is not in the current checkout");
        }
        Product product = cartItems.get(index).product();
        return applyQuantityChange(cartItems, product, index, newQuantity, activeSchemes);
    }

    /**
     * Increments the quantity of an existing checkout row by 1.
     */
    public CartItem increaseQuantity(
            ObservableList<CartItem> cartItems,
            String productId,
            List<Scheme> activeSchemes
    ) {
        Objects.requireNonNull(cartItems, "Cart items list is required");
        int index = findCartIndexByProductId(cartItems, productId);
        if (index < 0) {
            throw new IllegalArgumentException("Product is not in the current checkout");
        }
        CartItem existing = cartItems.get(index);
        return applyQuantityChange(cartItems, existing.product(), index, existing.quantity() + 1, activeSchemes);
    }

    /**
     * Decrements the quantity of an existing checkout row by 1, or removes it from the current
     * checkout if the quantity would drop to zero.
     */
    public Optional<CartItem> decreaseQuantity(
            ObservableList<CartItem> cartItems,
            String productId,
            List<Scheme> activeSchemes
    ) {
        Objects.requireNonNull(cartItems, "Cart items list is required");
        int index = findCartIndexByProductId(cartItems, productId);
        if (index < 0) {
            return Optional.empty();
        }
        CartItem existing = cartItems.get(index);
        if (existing.quantity() <= 1) {
            cartItems.remove(index);
            return Optional.empty();
        }
        CartItem updated = applyQuantityChange(
                cartItems, existing.product(), index, existing.quantity() - 1, activeSchemes
        );
        return Optional.of(updated);
    }

    /**
     * Removes a product from the current checkout list only (does not delete from product catalog).
     */
    public boolean removeProduct(ObservableList<CartItem> cartItems, String productId) {
        Objects.requireNonNull(cartItems, "Cart items list is required");
        int index = findCartIndexByProductId(cartItems, productId);
        if (index < 0) {
            return false;
        }
        cartItems.remove(index);
        return true;
    }

    private CartItem applyQuantityChange(
            ObservableList<CartItem> cartItems,
            Product product,
            int existingIndex,
            int targetQty,
            List<Scheme> activeSchemes
    ) {
        int availableStock = getAvailableStock(product);
        if (availableStock <= 0) {
            throw new IllegalStateException("'" + product.name() + "' is currently out of stock");
        }
        if (targetQty > availableStock) {
            throw new IllegalStateException(
                    "Requested quantity (" + targetQty + ") exceeds available stock ("
                            + availableStock + ") for '" + product.name() + "'"
            );
        }

        CheckoutLineSummary lineSummary;
        if (existingIndex >= 0) {
            CartItem existing = cartItems.get(existingIndex);
            CartItem resized = new CartItem(
                    product,
                    existing.appliedScheme(),
                    targetQty,
                    existing.unitPrice(),
                    existing.totalPrice(),
                    existing.approved(),
                    existing.approvedBy()
            );
            lineSummary = calculationService.recalculateCartItem(resized, activeSchemes);
        } else {
            lineSummary = calculationService.calculateLine(product, targetQty, activeSchemes);
        }

        CartItem candidateItem = lineSummary.cartItem();

        // Validate cumulative Controlled Quantity scheme limits across the entire cart before committing
        List<CartItem> candidateCart = new ArrayList<>(cartItems);
        if (existingIndex >= 0) {
            candidateCart.set(existingIndex, candidateItem);
        } else {
            candidateCart.add(candidateItem);
        }
        calculationService.calculateBill(candidateCart, activeSchemes, TransactionMode.CASH, null);

        if (existingIndex >= 0) {
            cartItems.set(existingIndex, candidateItem);
        } else {
            cartItems.add(candidateItem);
        }
        return candidateItem;
    }

    private static int findCartIndex(List<CartItem> cartItems, Product product) {
        for (int i = 0; i < cartItems.size(); i++) {
            Product p = cartItems.get(i).product();
            if (p != null && (p.productId().equals(product.productId())
                    || p.batchNo().equalsIgnoreCase(product.batchNo()))) {
                return i;
            }
        }
        return -1;
    }

    private static int findCartIndexByProductId(List<CartItem> cartItems, String productId) {
        if (productId == null || productId.isBlank()) {
            return -1;
        }
        for (int i = 0; i < cartItems.size(); i++) {
            Product p = cartItems.get(i).product();
            if (p != null && productId.equals(p.productId())) {
                return i;
            }
        }
        return -1;
    }
}
