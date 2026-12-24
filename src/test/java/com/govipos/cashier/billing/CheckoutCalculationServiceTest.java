package com.govipos.cashier.billing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.cashier.application.service.CheckoutCalculationService;
import com.govipos.cashier.domain.model.CartItem;
import com.govipos.cashier.domain.model.CheckoutBillSummary;
import com.govipos.cashier.domain.model.CheckoutLineSummary;
import com.govipos.cashier.domain.model.Customer;
import com.govipos.cashier.domain.model.Customer.CreditStatus;
import com.govipos.cashier.domain.model.Customer.CreditTier;
import com.govipos.cashier.domain.model.Product;
import com.govipos.cashier.domain.model.SaleTransaction.TransactionMode;
import com.govipos.cashier.domain.model.Scheme;
import com.govipos.cashier.domain.model.Scheme.SchemeType;
import com.govipos.cashier.infrastructure.persistence.DatabaseManager;
import com.govipos.cashier.infrastructure.persistence.ProductDao;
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

class CheckoutCalculationServiceTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-12-23T06:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path tempDir;

    private ProductDao productDao;
    private SchemeService schemeService;
    private CheckoutCalculationService calculationService;

    @BeforeEach
    void setUp() throws Exception {
        String dbUrl = "jdbc:sqlite:" + tempDir.resolve("test_checkout_calc.db");
        DatabaseManager dbManager = new DatabaseManager(dbUrl, null);
        dbManager.runMigrations();

        productDao = new ProductDao(dbManager);
        schemeService = new SchemeService(new SchemeDao(dbManager));
        calculationService = new CheckoutCalculationService(schemeService, productDao, FIXED_CLOCK);
    }

    @Test
    void calculatesLineAndBillWithControlledPriceSchemeFromDatabase() throws Exception {
        Scheme ureaScheme = schemeService.createScheme(
                "Govt. Urea 50kg Controlled Scheme",
                SchemeType.CONTROLLED_PRICE,
                "1450.00",
                "Fertilizers",
                "31 Dec 2026"
        );

        Product urea = new Product(
                "PROD-UREA-01",
                "890100000101",
                "BATCH-UR-2026A",
                "Urea 46% 50kg",
                "Fertilizer & Soil Nutrients",
                "bag",
                new BigDecimal("1800.00"),
                false,
                null
        );
        Product seeds = new Product(
                "PROD-SEED-01",
                "890100000202",
                "BATCH-SD-2026B",
                "Certified Paddy Seeds 5kg",
                "Certified Seeds & Grains",
                "pack",
                new BigDecimal("650.00"),
                false,
                null
        );
        productDao.saveProduct(urea);
        productDao.saveProduct(seeds);

        List<Scheme> activeSchemes = schemeService.getActiveSchemes();
        CheckoutLineSummary ureaLine = calculationService.calculateLineByBatchNo("BATCH-UR-2026A", 2, activeSchemes);
        CheckoutLineSummary seedLine = calculationService.calculateLineByCode("890100000202", 3, activeSchemes);

        // Urea: original 1800 * 2 = 3600, controlled 1450 * 2 = 2900, discount = 700
        assertEquals(new BigDecimal("1800.00"), ureaLine.originalUnitPrice());
        assertEquals(new BigDecimal("3600.00"), ureaLine.originalLineTotal());
        assertEquals(new BigDecimal("1450.00"), ureaLine.effectiveUnitPrice());
        assertEquals(new BigDecimal("700.00"), ureaLine.discountApplied());
        assertEquals(new BigDecimal("2900.00"), ureaLine.finalLineTotal());
        assertEquals(ureaScheme.schemeId(), ureaLine.appliedSchemeId());

        // Seeds: no matching scheme -> 650 * 3 = 1950, discount = 0
        assertEquals(new BigDecimal("1950.00"), seedLine.finalLineTotal());
        assertEquals(new BigDecimal("0.00"), seedLine.discountApplied());
        assertNull(seedLine.appliedSchemeId());

        CheckoutBillSummary bill = calculationService.calculateBill(
                List.of(ureaLine.cartItem(), seedLine.cartItem()),
                TransactionMode.CASH,
                null
        );

        assertEquals(2, bill.distinctItemCount());
        assertEquals(5, bill.totalQuantity());
        assertEquals(new BigDecimal("5550.00"), bill.subtotalBeforeDiscount());
        assertEquals(new BigDecimal("700.00"), bill.totalSchemeDiscount());
        assertEquals(new BigDecimal("4850.00"), bill.grandTotal());
        assertEquals(new BigDecimal("0.00"), bill.creditAmount());
        assertEquals(new BigDecimal("4850.00"), bill.remainingPayable());
        assertEquals(List.of(ureaScheme.schemeId()), bill.appliedSchemeIds());
        assertFalse(bill.hasPendingApprovals());
    }

    @Test
    void ignoresExpiredAndSoftDeletedSchemesWhenCalculatingTotal() throws Exception {
        schemeService.createScheme(
                "Expired Fertilizer Subsidy",
                SchemeType.CONTROLLED_PRICE,
                "1200.00",
                "Fertilizers",
                "30 Nov 2026"
        );
        Scheme deletedScheme = schemeService.createScheme(
                "Removed Fertilizer Cap",
                SchemeType.CONTROLLED_PRICE,
                "1100.00",
                "Fertilizers",
                "31 Dec 2026"
        );
        schemeService.deleteScheme(deletedScheme.schemeId());

        Product fertilizer = new Product(
                "PROD-FERT-02",
                "890100000303",
                "BATCH-FT-2026",
                "NPK Compound 25kg",
                "Fertilizers",
                "bag",
                new BigDecimal("2000.00"),
                false,
                null
        );
        productDao.saveProduct(fertilizer);

        CheckoutLineSummary line = calculationService.calculateLine(
                fertilizer, 2, schemeService.getActiveSchemes()
        );

        assertNull(line.appliedSchemeId());
        assertEquals(new BigDecimal("2000.00"), line.effectiveUnitPrice());
        assertEquals(new BigDecimal("0.00"), line.discountApplied());
        assertEquals(new BigDecimal("4000.00"), line.finalLineTotal());

        // Adding a valid non-expired scheme applies immediately on recalculation
        Scheme validScheme = schemeService.createScheme(
                "Active Fertilizer Ceiling",
                SchemeType.CONTROLLED_PRICE,
                "1600.00",
                "Fertilizers",
                "31 Dec 2026"
        );
        CheckoutBillSummary recalculated = calculationService.calculateBill(
                List.of(line.cartItem()),
                TransactionMode.CASH,
                null
        );
        assertEquals(new BigDecimal("4000.00"), recalculated.subtotalBeforeDiscount());
        assertEquals(new BigDecimal("800.00"), recalculated.totalSchemeDiscount());
        assertEquals(new BigDecimal("3200.00"), recalculated.grandTotal());
        assertEquals(List.of(validScheme.schemeId()), recalculated.appliedSchemeIds());
    }

    @Test
    void enforcesControlledQuantitySchemePerLineAndAcrossBatches() throws Exception {
        Scheme qtyCapScheme = schemeService.createScheme(
                "Agrochemical Quantity Cap",
                SchemeType.CONTROLLED_QUANTITY,
                "3",
                "Pesticides",
                "31 Dec 2026"
        );

        Product batchA = new Product(
                "PROD-PEST-A",
                "890200000101",
                "BATCH-PS-A",
                "Crop Protector A",
                "Crop Protection / Agrochemicals",
                "bottle",
                new BigDecimal("950.00"),
                true,
                null
        );
        Product batchB = new Product(
                "PROD-PEST-B",
                "890200000102",
                "BATCH-PS-B",
                "Crop Protector B",
                "Crop Protection / Agrochemicals",
                "bottle",
                new BigDecimal("1050.00"),
                true,
                null
        );

        List<Scheme> activeSchemes = schemeService.getActiveSchemes();

        // Within single-line cap (2 <= 3)
        CheckoutLineSummary lineA = calculationService.calculateLine(batchA, 2, activeSchemes);
        assertEquals(qtyCapScheme.schemeId(), lineA.appliedSchemeId());
        assertEquals(new BigDecimal("1900.00"), lineA.finalLineTotal());
        assertEquals(new BigDecimal("0.00"), lineA.discountApplied());

        // Single line exceeding cap (4 > 3)
        assertThrows(
                IllegalStateException.class,
                () -> calculationService.calculateLine(batchA, 4, activeSchemes)
        );

        // Two batches combined exceeding the same Controlled Quantity cap (2 + 2 = 4 > 3)
        CheckoutLineSummary lineB = calculationService.calculateLine(batchB, 2, activeSchemes);
        assertThrows(
                IllegalStateException.class,
                () -> calculationService.calculateBill(
                        List.of(lineA.cartItem(), lineB.cartItem()),
                        activeSchemes,
                        TransactionMode.CASH,
                        null
                )
        );
    }

    @Test
    void preservesRestrictedProductApprovalStateDuringRecalculation() throws Exception {
        Product restrictedHerbicide = new Product(
                "PROD-HERB-01",
                "890300000101",
                "BATCH-HB-01",
                "Restricted Herbicide 1L",
                "Herbicides",
                "bottle",
                new BigDecimal("1250.00"),
                true,
                null
        );

        CartItem unapproved = new CartItem(
                restrictedHerbicide, null, 2, new BigDecimal("1250.00"), new BigDecimal("2500.00"), false, null
        );
        CheckoutBillSummary pendingBill = calculationService.calculateBill(
                List.of(unapproved), List.of(), TransactionMode.CASH, null
        );
        assertTrue(pendingBill.hasPendingApprovals());
        assertFalse(pendingBill.lines().get(0).cartItem().approved());

        CartItem approved = new CartItem(
                restrictedHerbicide, null, 2, new BigDecimal("1250.00"), new BigDecimal("2500.00"), true, "MGR-PIL-01"
        );
        CheckoutBillSummary approvedBill = calculationService.calculateBill(
                List.of(approved), List.of(), TransactionMode.CASH, null
        );
        assertFalse(approvedBill.hasPendingApprovals());
        assertTrue(approvedBill.lines().get(0).cartItem().approved());
        assertEquals("MGR-PIL-01", approvedBill.lines().get(0).cartItem().approvedBy());
    }

    @Test
    void calculatesCreditAllocationWithoutDoubleCountingGrandTotal() throws Exception {
        schemeService.createScheme(
                "Govt. Urea 50kg Cap",
                SchemeType.CONTROLLED_PRICE,
                "1450.00",
                "Fertilizers",
                "31 Dec 2026"
        );
        Product urea = new Product(
                "PROD-UREA-09",
                "890400000101",
                "BATCH-UR-09",
                "Urea 46% 50kg",
                "Fertilizers",
                "bag",
                new BigDecimal("1800.00"),
                false,
                null
        );
        CartItem rawItem = new CartItem(
                urea, null, 2, new BigDecimal("1800.00"), new BigDecimal("3600.00"), true, null
        );

        // Customer with 5,000 limit and 0 used -> covers full 2,900 LKR bill
        Customer fullCreditCustomer = new Customer(
                "CUST-001", "Nimal Perera", "0771234567", "AGR-01",
                CreditTier.BRONZE, new BigDecimal("5000.00"), new BigDecimal("0.00"),
                new BigDecimal("0.00"), CreditStatus.PAYMENT_COMPLETE, false
        );
        CheckoutBillSummary fullCreditBill = calculationService.calculateBill(
                List.of(rawItem), TransactionMode.CREDIT, fullCreditCustomer
        );
        assertEquals(new BigDecimal("2900.00"), fullCreditBill.grandTotal());
        assertEquals(new BigDecimal("2900.00"), fullCreditBill.creditAmount());
        assertEquals(new BigDecimal("0.00"), fullCreditBill.remainingPayable());
        assertTrue(fullCreditBill.creditSufficient());

        // Customer with 5,000 limit and 3,000 already used (2,000 available) -> 2,000 credit + 900 remaining = 2,900
        Customer partialCreditCustomer = new Customer(
                "CUST-002", "Kamal Silva", "0712223344", "AGR-02",
                CreditTier.BRONZE, new BigDecimal("5000.00"), new BigDecimal("3000.00"),
                new BigDecimal("0.00"), CreditStatus.PAYMENT_DUE, false
        );
        CheckoutBillSummary partialCreditBill = calculationService.calculateBill(
                List.of(rawItem), TransactionMode.CREDIT, partialCreditCustomer
        );
        assertEquals(new BigDecimal("2900.00"), partialCreditBill.grandTotal());
        assertEquals(new BigDecimal("2000.00"), partialCreditBill.creditAmount());
        assertEquals(new BigDecimal("900.00"), partialCreditBill.remainingPayable());
        assertEquals(
                partialCreditBill.grandTotal(),
                partialCreditBill.creditAmount().add(partialCreditBill.remainingPayable())
        );
        assertFalse(partialCreditBill.creditSufficient());

        // Defaulted customer -> 0 credit allowed
        Customer defaultedCustomer = new Customer(
                "CUST-003", "Sunil Bandara", "0705556677", "AGR-03",
                CreditTier.BRONZE, new BigDecimal("5000.00"), new BigDecimal("1000.00"),
                new BigDecimal("0.00"), CreditStatus.DEFAULT, false
        );
        CheckoutBillSummary defaultedBill = calculationService.calculateBill(
                List.of(rawItem), TransactionMode.CREDIT, defaultedCustomer
        );
        assertEquals(new BigDecimal("0.00"), defaultedBill.creditAmount());
        assertEquals(new BigDecimal("2900.00"), defaultedBill.remainingPayable());
        assertFalse(defaultedBill.creditSufficient());
    }

    @Test
    void billSummaryControllerAutoRecalculatesOnSessionChanges() throws Exception {
        CashierSessionContext sessionContext = new CashierSessionContext();
        BillSummaryController controller = new BillSummaryController();
        controller.init(sessionContext, calculationService);

        assertEquals(new BigDecimal("0.00"), sessionContext.getBillSummary().grandTotal());

        Product urea = new Product(
                "PROD-AUTO-01",
                "890500000101",
                "BATCH-AUTO-01",
                "Urea 46% 50kg",
                "Fertilizers",
                "bag",
                new BigDecimal("1800.00"),
                false,
                null
        );

        // 1. Add product to cart -> bill updates automatically
        CartItem qtyOne = new CartItem(
                urea, null, 1, new BigDecimal("1800.00"), new BigDecimal("1800.00"), true, null
        );
        sessionContext.getCartItems().add(qtyOne);
        assertEquals(new BigDecimal("1800.00"), sessionContext.getBillSummary().grandTotal());
        assertEquals(new BigDecimal("0.00"), sessionContext.getBillSummary().totalSchemeDiscount());

        // 2. Increase quantity -> bill updates automatically
        CartItem qtyThree = new CartItem(
                urea, null, 3, new BigDecimal("1800.00"), new BigDecimal("5400.00"), true, null
        );
        sessionContext.getCartItems().set(0, qtyThree);
        assertEquals(new BigDecimal("5400.00"), sessionContext.getBillSummary().grandTotal());
        assertEquals(3, sessionContext.getBillSummary().totalQuantity());

        // 3. Active scheme syncs into CashierSessionContext -> discount applies automatically
        Scheme ureaCap = schemeService.createScheme(
                "Govt. Urea 50kg Cap",
                SchemeType.CONTROLLED_PRICE,
                "1500.00",
                "Fertilizers",
                "31 Dec 2026"
        );
        sessionContext.getActiveSchemes().setAll(schemeService.getActiveSchemes());
        CheckoutBillSummary discounted = sessionContext.getBillSummary();
        assertNotNull(discounted);
        assertEquals(new BigDecimal("5400.00"), discounted.subtotalBeforeDiscount());
        assertEquals(new BigDecimal("900.00"), discounted.totalSchemeDiscount());
        assertEquals(new BigDecimal("4500.00"), discounted.grandTotal());
        assertEquals(List.of(ureaCap.schemeId()), discounted.appliedSchemeIds());

        // 4. Switch to Credit mode & select customer -> credit allocation updates automatically
        sessionContext.setTransactionMode(TransactionMode.CREDIT);
        assertFalse(sessionContext.getBillSummary().creditSufficient());

        Customer creditCustomer = new Customer(
                "CUST-010", "Priyantha J.", "0779998877", "AGR-10",
                CreditTier.BRONZE, new BigDecimal("5000.00"), new BigDecimal("0.00"),
                new BigDecimal("0.00"), CreditStatus.PAYMENT_COMPLETE, false
        );
        sessionContext.setSelectedCustomer(creditCustomer);
        assertTrue(sessionContext.getBillSummary().creditSufficient());
        assertEquals(new BigDecimal("4500.00"), sessionContext.getBillSummary().creditAmount());
        assertEquals(new BigDecimal("0.00"), sessionContext.getBillSummary().remainingPayable());

        // 5. Clear transaction -> resets bill summary cleanly
        sessionContext.clearTransaction();
        assertTrue(sessionContext.getBillSummary().isEmpty());
        assertEquals(new BigDecimal("0.00"), sessionContext.getBillSummary().grandTotal());
    }
}
