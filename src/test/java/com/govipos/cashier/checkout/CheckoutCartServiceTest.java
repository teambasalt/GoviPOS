package com.govipos.cashier.checkout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.cashier.application.service.CheckoutCalculationService;
import com.govipos.cashier.application.service.CheckoutCartService;
import com.govipos.cashier.domain.model.CartItem;
import com.govipos.cashier.domain.model.Product;
import com.govipos.cashier.domain.model.Scheme;
import com.govipos.cashier.domain.model.Scheme.SchemeType;
import com.govipos.cashier.infrastructure.persistence.DatabaseManager;
import com.govipos.cashier.infrastructure.persistence.HardcodedProductRepository;
import com.govipos.cashier.presentation.BillSummaryController;
import com.govipos.cashier.presentation.CashierSessionContext;
import com.govipos.common.schemes.SchemeDao;
import com.govipos.common.schemes.SchemeService;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CheckoutCartServiceTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-12-25T10:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path tempDir;

    private HardcodedProductRepository productRepository;
    private SchemeService schemeService;
    private CheckoutCalculationService calculationService;
    private CheckoutCartService cartService;

    @BeforeEach
    void setUp() throws Exception {
        String dbUrl = "jdbc:sqlite:" + tempDir.resolve("test_checkout_cart.db");
        DatabaseManager dbManager = new DatabaseManager(dbUrl, null);
        dbManager.runMigrations();

        productRepository = new HardcodedProductRepository();
        schemeService = new SchemeService(new SchemeDao(dbManager));
        calculationService = new CheckoutCalculationService(schemeService, productRepository, FIXED_CLOCK);
        cartService = new CheckoutCartService(productRepository, calculationService);
    }

    @Test
    void searchesHardcodedProductsByNameBatchAndBarcode() {
        List<Product> all = cartService.searchProducts("");
        assertEquals(9, all.size());

        List<Product> ureaMatches = cartService.searchProducts("Urea");
        assertEquals(1, ureaMatches.size());
        assertEquals("PROD-001", ureaMatches.get(0).productId());

        List<Product> paddyMatches = cartService.searchProducts("Paddy");
        assertEquals(2, paddyMatches.size());

        assertTrue(cartService.findByCode("BATCH-SD-2026A").isPresent());
        assertTrue(cartService.findByCode("890100300006").isPresent());
    }

    @Test
    void mergesDuplicateProductAddsAndUpdatesBillAutomatically() throws Exception {
        CashierSessionContext sessionContext = new CashierSessionContext();
        BillSummaryController billSummaryController = new BillSummaryController();
        billSummaryController.init(sessionContext, calculationService);

        Scheme ureaCap = schemeService.createScheme(
                "Govt. Urea 50kg Cap",
                SchemeType.CONTROLLED_PRICE,
                "1450.00",
                "Fertilizers",
                "31 Dec 2026"
        );
        sessionContext.getActiveSchemes().setAll(schemeService.getActiveSchemes());

        Product urea = cartService.searchProducts("Urea").get(0);
        int initialStock = cartService.getAvailableStock(urea);

        // Add Urea twice -> single merged row with qty 3, scheme applied automatically
        cartService.addProduct(sessionContext.getCartItems(), urea, 1, sessionContext.getActiveSchemes());
        cartService.addProduct(sessionContext.getCartItems(), urea, 2, sessionContext.getActiveSchemes());

        assertEquals(1, sessionContext.getCartItems().size());
        CartItem row = sessionContext.getCartItems().get(0);
        assertEquals(3, row.quantity());
        assertEquals(new BigDecimal("1450.00"), row.unitPrice());
        assertEquals(new BigDecimal("4350.00"), row.totalPrice());
        assertEquals(ureaCap.schemeId(), row.appliedScheme().schemeId());
        assertEquals(new BigDecimal("4350.00"), sessionContext.getBillSummary().grandTotal());
        assertEquals(new BigDecimal("1050.00"), sessionContext.getBillSummary().totalSchemeDiscount());

        // Inventory stock is NOT deducted during checkout cart operations
        assertEquals(initialStock, cartService.getAvailableStock(urea));
    }

    @Test
    void supportsIncreaseDecreaseManualUpdateAndCheckoutRemovalWithoutDeletingCatalog() {
        CashierSessionContext sessionContext = new CashierSessionContext();
        BillSummaryController billSummaryController = new BillSummaryController();
        billSummaryController.init(sessionContext, calculationService);

        Product seeds = cartService.searchProducts("BG-352").get(0);
        cartService.addProduct(sessionContext.getCartItems(), seeds, 2, List.of());

        cartService.increaseQuantity(sessionContext.getCartItems(), seeds.productId(), List.of());
        assertEquals(3, sessionContext.getCartItems().get(0).quantity());
        assertEquals(new BigDecimal("1950.00"), sessionContext.getBillSummary().grandTotal());

        cartService.updateQuantity(sessionContext.getCartItems(), seeds.productId(), 5, List.of());
        assertEquals(5, sessionContext.getCartItems().get(0).quantity());
        assertEquals(new BigDecimal("3250.00"), sessionContext.getBillSummary().grandTotal());

        cartService.decreaseQuantity(sessionContext.getCartItems(), seeds.productId(), List.of());
        assertEquals(4, sessionContext.getCartItems().get(0).quantity());

        // Removing from checkout does not remove from catalog
        assertTrue(cartService.removeProduct(sessionContext.getCartItems(), seeds.productId()));
        assertTrue(sessionContext.getCartItems().isEmpty());
        assertEquals(new BigDecimal("0.00"), sessionContext.getBillSummary().grandTotal());
        assertTrue(productRepository.findById(seeds.productId()).isPresent());

        // Decreasing from qty 1 removes the row cleanly
        cartService.addProduct(sessionContext.getCartItems(), seeds, 1, List.of());
        assertTrue(cartService.decreaseQuantity(sessionContext.getCartItems(), seeds.productId(), List.of()).isEmpty());
        assertTrue(sessionContext.getCartItems().isEmpty());
    }

    @Test
    void preventsExceedingAvailableStockAndControlledQuantityLimits() throws Exception {
        CashierSessionContext sessionContext = new CashierSessionContext();
        schemeService.createScheme(
                "Herbicide Max Cap",
                SchemeType.CONTROLLED_QUANTITY,
                "4",
                "Herbicides",
                "31 Dec 2026"
        );
        sessionContext.getActiveSchemes().setAll(schemeService.getActiveSchemes());

        // Selective Paddy Herbicide has stock 10 and scheme cap 4
        Product herbicide = cartService.searchProducts("Selective Paddy Herbicide").get(0);
        assertThrows(
                IllegalStateException.class,
                () -> cartService.addProduct(sessionContext.getCartItems(), herbicide, 5, sessionContext.getActiveSchemes())
        );
        assertTrue(sessionContext.getCartItems().isEmpty());

        // Certified BG-352 Paddy Seeds has stock 60 and no scheme cap -> 61 is blocked by stock
        Product seeds = cartService.searchProducts("BG-352").get(0);
        assertThrows(
                IllegalStateException.class,
                () -> cartService.addProduct(sessionContext.getCartItems(), seeds, 61, sessionContext.getActiveSchemes())
        );
        assertFalse(sessionContext.getCartItems().stream().anyMatch(ci -> ci.product().equals(seeds)));
    }
}
