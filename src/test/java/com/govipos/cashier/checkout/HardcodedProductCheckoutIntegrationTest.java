package com.govipos.cashier.checkout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.cashier.application.service.CheckoutCalculationService;
import com.govipos.cashier.application.service.CheckoutCartService;
import com.govipos.cashier.domain.model.CheckoutBillSummary;
import com.govipos.cashier.domain.model.Customer;
import com.govipos.cashier.domain.model.Customer.CreditStatus;
import com.govipos.cashier.domain.model.Customer.CreditTier;
import com.govipos.cashier.domain.model.Product;
import com.govipos.cashier.domain.model.SaleTransaction.TransactionMode;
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

/**
 * End-to-end test cases exercising the hardcoded product table ({@link HardcodedProductRepository}),
 * {@link CheckoutCartService}, {@link CheckoutCalculationService}, and {@link BillSummaryController}.
 */
class HardcodedProductCheckoutIntegrationTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-12-25T18:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path tempDir;

    private HardcodedProductRepository productRepository;
    private SchemeService schemeService;
    private CheckoutCalculationService calculationService;
    private CheckoutCartService cartService;
    private CashierSessionContext sessionContext;

    @BeforeEach
    void setUp() throws Exception {
        String dbUrl = "jdbc:sqlite:" + tempDir.resolve("test_hardcoded_checkout.db");
        DatabaseManager dbManager = new DatabaseManager(dbUrl, null);
        dbManager.runMigrations();

        productRepository = new HardcodedProductRepository();
        schemeService = new SchemeService(new SchemeDao(dbManager));
        calculationService = new CheckoutCalculationService(schemeService, productRepository, FIXED_CLOCK);
        cartService = new CheckoutCartService(productRepository, calculationService);

        sessionContext = new CashierSessionContext();
        BillSummaryController billSummaryController = new BillSummaryController();
        billSummaryController.init(sessionContext, calculationService);
    }

    @Test
    void multiProductCheckoutFromHardcodedTableWithControlledPriceScheme() throws Exception {
        // Controlled Price scheme caps Fertilizer products at Rs. 1,450.00
        Scheme fertilizerCap = schemeService.createScheme(
                "Govt. Fertilizer Subsidy Cap",
                SchemeType.CONTROLLED_PRICE,
                "1450.00",
                "Fertilizers",
                "31 Dec 2026"
        );
        sessionContext.getActiveSchemes().setAll(schemeService.getActiveSchemes());

        // 1. Add Urea 46% (Rs. 1,800 -> capped to Rs. 1,450), qty 2 => Orig 3,600, Final 2,900, Disc 700
        Product urea = cartService.searchProducts("Urea 46%").get(0);
        cartService.addProduct(sessionContext.getCartItems(), urea, 2, sessionContext.getActiveSchemes());

        // 2. Add Triple Super Phosphate (Rs. 2,250 -> capped to Rs. 1,450), qty 1 => Orig 2,250, Final 1,450, Disc 800
        Product tsp = cartService.searchProducts("Triple Super Phosphate").get(0);
        cartService.addProduct(sessionContext.getCartItems(), tsp, 1, sessionContext.getActiveSchemes());

        // 3. Add Certified BG-352 Paddy Seeds (Rs. 650, no scheme), qty 4 => Orig 2,600, Final 2,600, Disc 0
        Product seeds = cartService.searchProducts("BG-352").get(0);
        cartService.addProduct(sessionContext.getCartItems(), seeds, 4, sessionContext.getActiveSchemes());

        CheckoutBillSummary summary = sessionContext.getBillSummary();
        assertEquals(3, summary.distinctItemCount());
        assertEquals(7, summary.totalQuantity());
        assertEquals(new BigDecimal("8450.00"), summary.subtotalBeforeDiscount());
        assertEquals(new BigDecimal("1500.00"), summary.totalSchemeDiscount());
        assertEquals(new BigDecimal("6950.00"), summary.grandTotal());
        assertEquals(List.of(fertilizerCap.schemeId()), summary.appliedSchemeIds());
        assertFalse(summary.hasPendingApprovals());

        // Increase Urea by 1 (now qty 3) -> Orig +1800 = 10,250; Disc +350 = 1,850; Grand Total = 8,400
        cartService.increaseQuantity(sessionContext.getCartItems(), urea.productId(), sessionContext.getActiveSchemes());
        CheckoutBillSummary afterIncrease = sessionContext.getBillSummary();
        assertEquals(8, afterIncrease.totalQuantity());
        assertEquals(new BigDecimal("10250.00"), afterIncrease.subtotalBeforeDiscount());
        assertEquals(new BigDecimal("1850.00"), afterIncrease.totalSchemeDiscount());
        assertEquals(new BigDecimal("8400.00"), afterIncrease.grandTotal());

        // Remove TSP from checkout -> Orig 8,000; Disc 1,050; Grand Total = 6,950
        cartService.removeProduct(sessionContext.getCartItems(), tsp.productId());
        CheckoutBillSummary afterRemove = sessionContext.getBillSummary();
        assertEquals(2, afterRemove.distinctItemCount());
        assertEquals(new BigDecimal("8000.00"), afterRemove.subtotalBeforeDiscount());
        assertEquals(new BigDecimal("1050.00"), afterRemove.totalSchemeDiscount());
        assertEquals(new BigDecimal("6950.00"), afterRemove.grandTotal());
    }

    @Test
    void restrictedProductsAndControlledQuantitySchemeInHardcodedCatalog() throws Exception {
        schemeService.createScheme(
                "Pesticide Quantity Limit",
                SchemeType.CONTROLLED_QUANTITY,
                "3",
                "Pesticides",
                "31 Dec 2026"
        );
        sessionContext.getActiveSchemes().setAll(schemeService.getActiveSchemes());

        // Abamectin Crop Protector is restricted=true, category=Pesticides, unitPrice=1450.00
        Product abamectin = cartService.searchProducts("Abamectin").get(0);
        assertTrue(abamectin.restricted());

        cartService.addProduct(sessionContext.getCartItems(), abamectin, 2, sessionContext.getActiveSchemes());
        CheckoutBillSummary bill = sessionContext.getBillSummary();
        assertTrue(bill.hasPendingApprovals());
        assertEquals(new BigDecimal("2900.00"), bill.grandTotal());

        // Adding 2 more would make qty 4 > cap 3 -> blocked cleanly without mutating cart
        assertThrows(
                IllegalStateException.class,
                () -> cartService.addProduct(sessionContext.getCartItems(), abamectin, 2, sessionContext.getActiveSchemes())
        );
        assertEquals(2, sessionContext.getCartItems().get(0).quantity());
        assertEquals(new BigDecimal("2900.00"), sessionContext.getBillSummary().grandTotal());
    }

    @Test
    void creditModeSplitWithHardcodedProductsAndSchemeDiscount() throws Exception {
        schemeService.createScheme(
                "Govt. Fertilizer Subsidy Cap",
                SchemeType.CONTROLLED_PRICE,
                "1450.00",
                "Fertilizers",
                "31 Dec 2026"
        );
        sessionContext.getActiveSchemes().setAll(schemeService.getActiveSchemes());

        // Urea qty 3 (capped to 1450 * 3 = 4350) + Vermicompost qty 2 (850 * 2 = 1700) => Grand Total 6,050.00
        Product urea = cartService.searchProducts("Urea 46%").get(0);
        Product compost = cartService.searchProducts("Vermicompost").get(0);
        cartService.addProduct(sessionContext.getCartItems(), urea, 3, sessionContext.getActiveSchemes());
        cartService.addProduct(sessionContext.getCartItems(), compost, 2, sessionContext.getActiveSchemes());

        // Bronze customer with 5,000 limit and 1,000 used => 4,000 available credit
        Customer customer = new Customer(
                "CUST-TEST-1", "Saman Kumara", "0775551234", "AGR-901",
                CreditTier.BRONZE, new BigDecimal("5000.00"), new BigDecimal("1000.00"),
                new BigDecimal("0.00"), CreditStatus.PAYMENT_DUE, false
        );
        sessionContext.setTransactionMode(TransactionMode.CREDIT);
        sessionContext.setSelectedCustomer(customer);

        CheckoutBillSummary creditBill = sessionContext.getBillSummary();
        assertEquals(new BigDecimal("7100.00"), creditBill.subtotalBeforeDiscount());
        assertEquals(new BigDecimal("1050.00"), creditBill.totalSchemeDiscount());
        assertEquals(new BigDecimal("6050.00"), creditBill.grandTotal());
        assertEquals(new BigDecimal("4000.00"), creditBill.creditAmount());
        assertEquals(new BigDecimal("2050.00"), creditBill.remainingPayable());
        assertFalse(creditBill.creditSufficient());
    }
}
