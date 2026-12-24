package com.govipos.inventory.item;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.inventory.application.service.AddItemService;
import com.govipos.inventory.domain.model.Category;
import com.govipos.inventory.domain.model.Product;
import com.govipos.inventory.domain.port.ProductApiPort;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class AddItemServiceTest {

    private static final Category FERTILIZER = new Category(1, "Fertilizer");

    private static ProductApiPort stubPort() {
        return new ProductApiPort() {
            @Override
            public CompletableFuture<List<Category>> getCategories() {
                return CompletableFuture.completedFuture(List.of(FERTILIZER));
            }

            @Override
            public CompletableFuture<Product> createProduct(Product product) {
                return CompletableFuture.completedFuture(new Product(
                        1,
                        product.name(),
                        product.categoryId(),
                        product.unit(),
                        product.minQuantity(),
                        product.maxQuantity(),
                        product.costPrice(),
                        product.salePrice(),
                        "active"
                ));
            }
        };
    }

    @Test
    void validatesAndRegistersItemWithBigDecimalPrecision() {
        AddItemService service = new AddItemService(stubPort());

        Product saved = service.registerItem(
                "  Urea 46% Nitrogen  ",
                FERTILIZER,
                "kg",
                "20",
                "500",
                "3600.50",
                "4250.75"
        ).join();

        assertEquals(1, saved.id());
        assertEquals("Urea 46% Nitrogen", saved.name());
        assertEquals(1, saved.categoryId());
        assertEquals("kg", saved.unit());
        assertEquals(new BigDecimal("20"), saved.minQuantity());
        assertEquals(new BigDecimal("500"), saved.maxQuantity());
        assertEquals(new BigDecimal("3600.50"), saved.costPrice());
        assertEquals(new BigDecimal("4250.75"), saved.salePrice());
        assertEquals("active", saved.status());
    }

    @Test
    void detectsWhenSalePriceIsLowerThanCostPrice() {
        assertTrue(AddItemService.isSalePriceLowerThanCost("1500.00", "1200.00"));
        assertFalse(AddItemService.isSalePriceLowerThanCost("1500.00", "1500.00"));
        assertFalse(AddItemService.isSalePriceLowerThanCost("1500.00", "1800.00"));
    }

    @Test
    void rejectsInvalidFields() {
        AddItemService service = new AddItemService(stubPort());

        assertThrows(IllegalArgumentException.class,
                () -> service.registerItem("   ", FERTILIZER, "kg", "10", "100", "100", "150"));
        assertNotNull(AddItemService.validateCategory(null));
        assertNotNull(AddItemService.validateUnit("box"));
        assertNull(AddItemService.validateUnit("litre"));
        assertNull(AddItemService.validateUnit("packet"));
        assertNotNull(AddItemService.validateMinQuantity("-1"));
        assertNull(AddItemService.validateMinQuantity("0"));
        assertNotNull(AddItemService.validateMaxQuantity("20", "20"));
        assertNotNull(AddItemService.validateMaxQuantity("10", "20"));
        assertNotNull(AddItemService.validateCostPrice("0"));
        assertNotNull(AddItemService.validateSalePrice("-5"));
    }
}
