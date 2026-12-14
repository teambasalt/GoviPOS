package com.govipos.cashier.txmode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.cashier.application.service.TransactionModeService;
import com.govipos.cashier.domain.model.Customer;
import com.govipos.cashier.domain.model.Customer.CreditStatus;
import com.govipos.cashier.domain.model.Customer.CreditTier;
import com.govipos.cashier.domain.model.SaleTransaction.TransactionMode;
import com.govipos.cashier.infrastructure.persistence.CustomerCreditDao;
import com.govipos.cashier.infrastructure.persistence.DatabaseManager;
import com.govipos.cashier.presentation.CashierSessionContext;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TransactionModeServiceTest {

    @TempDir
    Path tempDir;

    private CustomerCreditDao customerCreditDao;
    private TransactionModeService txModeService;

    @BeforeEach
    void setUp() throws Exception {
        String dbUrl = "jdbc:sqlite:" + tempDir.resolve("test_txmode.db");
        DatabaseManager dbManager = new DatabaseManager(dbUrl, null);
        dbManager.runMigrations();
        customerCreditDao = new CustomerCreditDao(dbManager);
        txModeService = new TransactionModeService(customerCreditDao);
    }

    @Test
    void v0102CumulativeCreditPurchaseRepaymentProgressAndUpgradeFlow() throws Exception {
        // 1. New customer registers -> defaults to Bronze tier (5000 LKR available)
        Customer customer = txModeService.registerCustomer("Kevin Silva", "+94 77 123 4567", "AGR-PIL-842");
        assertEquals(CreditTier.BRONZE, customer.creditTier());
        assertEquals(new BigDecimal("5000.00"), customer.availableCredit());
        assertEquals(0, customer.tierProgressPercent());

        // 2. Purchases 2000 LKR on credit -> available drops from 5000 to 3000 LKR
        customer = txModeService.recordCreditPurchase(customer, new BigDecimal("2000.00"));
        assertEquals(new BigDecimal("3000.00"), customer.availableCredit());
        assertEquals(new BigDecimal("2000.00"), customer.repaymentsDue());

        // 3. Next day repays 2000 LKR -> progress bar fills to 2/5 (40%), showing 3000 more under Bronze
        customer = txModeService.processRepaymentAndUpgrade(customer, new BigDecimal("2000.00"));
        assertEquals(CreditTier.BRONZE, customer.creditTier());
        assertEquals(40, customer.tierProgressPercent());
        assertEquals(new BigDecimal("3000.00"), customer.remainingToUpgrade());
        assertEquals(new BigDecimal("0.00"), customer.repaymentsDue());

        // 4. Wants to purchase 4000 LKR on credit -> blocked because 2000 of 5000 tier limit already used (max 3000 left)
        assertFalse(txModeService.isTransactionAllowed(TransactionMode.CREDIT, customer, new BigDecimal("4000.00")));
        assertTrue(txModeService.isTransactionAllowed(TransactionMode.CREDIT, customer, new BigDecimal("3000.00")));

        // 5. Purchases remaining 3000 LKR and repays it (+ 5% fee = 3150.00 LKR) -> upgrades to Silver (10,000 LKR)
        customer = txModeService.recordCreditPurchase(customer, new BigDecimal("3000.00"));
        assertEquals(new BigDecimal("150.00"), txModeService.calculateProcessingFee(customer.repaymentsDue()));
        assertEquals(new BigDecimal("3150.00"), txModeService.calculateRepaymentWithFee(customer.repaymentsDue()));

        customer = txModeService.processRepaymentAndUpgrade(customer, new BigDecimal("3000.00"));
        assertEquals(CreditTier.SILVER, customer.creditTier());
        assertEquals(new BigDecimal("10000.00"), customer.creditLimit());
        assertEquals(new BigDecimal("10000.00"), customer.availableCredit());
        assertEquals(0, customer.tierProgressPercent());
        assertEquals(CreditStatus.PAYMENT_COMPLETE, customer.creditStatus());
    }

    @Test
    void customerRegisterEditDynamicSearchAndSoftDelete() throws Exception {
        CashierSessionContext context = new CashierSessionContext();

        Customer c1 = txModeService.registerCustomer("Priyantha Jayasuriya", "0771112233", "NIC-1");
        Customer c2 = txModeService.registerCustomer("Nimal Perera", "0719998877", "NIC-2");
        context.setSelectedCustomer(c2);

        // Edit customer profile
        Customer editedC1 = txModeService.updateCustomer(c1, "Priyantha J.", "0771112244", "NIC-1B");
        assertEquals("Priyantha J.", editedC1.name());

        // Dynamic search by name or phone
        List<Customer> byPhone = txModeService.searchCustomers("077111");
        assertEquals(1, byPhone.size());
        assertEquals(editedC1.customerId(), byPhone.get(0).customerId());

        // Soft delete c2 -> removed from active search & clears context selection, but still recoverable in DB
        assertTrue(txModeService.softDeleteCustomer(context, c2.customerId()));
        assertNull(context.getSelectedCustomer());
        assertTrue(customerCreditDao.findById(c2.customerId()).isEmpty());
        Customer softDeletedRecord = customerCreditDao.findByIdIncludingDeleted(c2.customerId()).orElseThrow();
        assertTrue(softDeletedRecord.deleted());
    }
}
