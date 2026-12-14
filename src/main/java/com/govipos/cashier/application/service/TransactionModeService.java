package com.govipos.cashier.application.service;

import com.govipos.cashier.application.port.CashierSessionPort;
import com.govipos.cashier.domain.model.Customer;
import com.govipos.cashier.domain.model.Customer.CreditStatus;
import com.govipos.cashier.domain.model.Customer.CreditTier;
import com.govipos.cashier.domain.model.SaleTransaction.TransactionMode;
import com.govipos.cashier.domain.port.CustomerCreditRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Application use-case service for switching transaction modes (Cash vs. Credit),
 * customer profile registration/editing/soft-delete/search, credit purchases,
 * and cumulative tier repayment progression.
 */
public class TransactionModeService {

    private static final BigDecimal CREDIT_FEE_RATE = new BigDecimal("0.05");
    private static final BigDecimal CREDIT_FEE_MULTIPLIER = new BigDecimal("1.05");

    private final CustomerCreditRepository customerCreditRepository;

    public TransactionModeService(CustomerCreditRepository customerCreditRepository) {
        this.customerCreditRepository = Objects.requireNonNull(customerCreditRepository);
    }

    public void switchMode(CashierSessionPort context, TransactionMode mode) {
        Objects.requireNonNull(context, "Session context is required");
        Objects.requireNonNull(mode, "Transaction mode is required");
        context.setTransactionMode(mode);
    }

    public boolean isTransactionAllowed(TransactionMode mode, Customer customer, BigDecimal amountLkr) {
        if (mode == TransactionMode.CASH) {
            return true; // Cash sales do not require a registered customer profile
        }
        if (customer == null || customer.deleted() || customer.creditStatus() == CreditStatus.DEFAULT) {
            return false;
        }
        BigDecimal required = amountLkr != null ? amountLkr : BigDecimal.ZERO;
        return required.compareTo(customer.availableCredit()) <= 0;
    }

    /**
     * Registers a new customer starting in BRONZE tier (5000.00 LKR credit limit).
     */
    public Customer registerCustomer(String name, String phone, String regNo) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Customer name is required");
        }
        if (phone == null || phone.isBlank()) {
            throw new IllegalArgumentException("Phone number is required");
        }
        String customerId = "CUST-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        Customer created = new Customer(
                customerId,
                name.trim(),
                phone.trim(),
                regNo != null ? regNo.trim() : "",
                CreditTier.BRONZE,
                tierAllowanceLkr(CreditTier.BRONZE),
                new BigDecimal("0.00"),
                new BigDecimal("0.00"),
                CreditStatus.PAYMENT_COMPLETE,
                false
        );
        customerCreditRepository.saveCustomer(created);
        return created;
    }

    /**
     * Updates an existing customer's profile details while preserving credit tier progress.
     */
    public Customer updateCustomer(Customer existing, String newName, String newPhone, String newRegNo) {
        Objects.requireNonNull(existing, "Existing customer is required");
        if (newName == null || newName.isBlank()) {
            throw new IllegalArgumentException("Customer name is required");
        }
        if (newPhone == null || newPhone.isBlank()) {
            throw new IllegalArgumentException("Phone number is required");
        }
        Customer updated = new Customer(
                existing.customerId(),
                newName.trim(),
                newPhone.trim(),
                newRegNo != null ? newRegNo.trim() : "",
                existing.creditTier(),
                existing.creditLimit(),
                existing.creditUsed(),
                existing.repaidAmount(),
                existing.creditStatus(),
                existing.deleted()
        );
        customerCreditRepository.saveCustomer(updated);
        return updated;
    }

    /**
     * Soft-deletes a customer profile and clears selection if currently active.
     */
    public boolean softDeleteCustomer(CashierSessionPort context, String customerId) {
        boolean deleted = customerCreditRepository.softDeleteCustomer(customerId);
        if (deleted && context != null && context.getSelectedCustomer() != null
                && customerId.equals(context.getSelectedCustomer().customerId())) {
            context.setSelectedCustomer(null);
        }
        return deleted;
    }

    /**
     * Dynamic search by name or telephone number (returns recent registrations when query is empty).
     */
    public List<Customer> searchCustomers(String query) {
        return customerCreditRepository.searchActiveCustomers(query);
    }

    /**
     * Records a credit sale deduction against the customer's current tier allowance.
     * Example: Bronze customer (limit 5000) buys 2000 on credit -> creditUsed becomes 2000, available becomes 3000.
     */
    public Customer recordCreditPurchase(Customer customer, BigDecimal saleAmountLkr) {
        Objects.requireNonNull(customer, "Customer is required for credit purchase");
        Objects.requireNonNull(saleAmountLkr, "Sale amount is required");
        if (!isTransactionAllowed(TransactionMode.CREDIT, customer, saleAmountLkr)) {
            throw new IllegalStateException("Insufficient available credit in current tier");
        }
        BigDecimal newUsed = customer.creditUsed().add(saleAmountLkr).setScale(2, RoundingMode.HALF_UP);
        BigDecimal repaid = customer.repaidAmount() != null ? customer.repaidAmount() : BigDecimal.ZERO;
        CreditStatus status = newUsed.compareTo(repaid) > 0
                ? CreditStatus.PAYMENT_DUE
                : CreditStatus.PAYMENT_COMPLETE;

        Customer updated = new Customer(
                customer.customerId(),
                customer.name(),
                customer.phone(),
                customer.regNo(),
                customer.creditTier(),
                customer.creditLimit(),
                newUsed,
                repaid,
                status,
                customer.deleted()
        );
        customerCreditRepository.saveCustomer(updated);
        return updated;
    }

    public BigDecimal calculateProcessingFee(BigDecimal principalLkr) {
        Objects.requireNonNull(principalLkr, "Principal amount is required");
        return principalLkr.multiply(CREDIT_FEE_RATE).setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal calculateRepaymentWithFee(BigDecimal principalLkr) {
        Objects.requireNonNull(principalLkr, "Principal amount is required");
        return principalLkr.multiply(CREDIT_FEE_MULTIPLIER).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Processes repayment of principal (excluding the 5% fee) toward the customer's tier progression.
     * - Increases repaidAmount by repaidPrincipalLkr ( filling the tier progression bar).
     * - Note: creditUsed within the current tier is NOT reset on partial tier repayment,
     *   so availableCredit remains (creditLimit - creditUsed) until the full tier allowance is repaid.
     * - Once total repaidAmount reaches creditLimit, upgrades to the next CreditTier and resets
     *   creditUsed and repaidAmount to 0.00 for the new tier.
     */
    public Customer processRepaymentAndUpgrade(Customer customer, BigDecimal repaidPrincipalLkr) {
        Objects.requireNonNull(customer, "Customer is required");
        Objects.requireNonNull(repaidPrincipalLkr, "Repaid principal is required");

        BigDecimal currentRepaid = customer.repaidAmount() != null ? customer.repaidAmount() : BigDecimal.ZERO;
        BigDecimal newRepaid = currentRepaid.add(repaidPrincipalLkr)
                .min(customer.creditLimit())
                .setScale(2, RoundingMode.HALF_UP);

        CreditTier nextTier = customer.creditTier();
        BigDecimal nextLimit = customer.creditLimit();
        BigDecimal nextUsed = customer.creditUsed().setScale(2, RoundingMode.HALF_UP);
        BigDecimal nextRepaid = newRepaid;

        // Upgrade tier when customer completes full repayment of current tier allowance
        if (newRepaid.compareTo(customer.creditLimit()) >= 0) {
            nextTier = upgradeTier(customer.creditTier());
            nextLimit = tierAllowanceLkr(nextTier);
            nextUsed = new BigDecimal("0.00");
            nextRepaid = new BigDecimal("0.00");
        }

        CreditStatus nextStatus = nextUsed.compareTo(nextRepaid) <= 0
                ? CreditStatus.PAYMENT_COMPLETE
                : CreditStatus.PAYMENT_DUE;

        Customer updated = new Customer(
                customer.customerId(),
                customer.name(),
                customer.phone(),
                customer.regNo(),
                nextTier,
                nextLimit,
                nextUsed,
                nextRepaid,
                nextStatus,
                customer.deleted()
        );
        customerCreditRepository.saveCustomer(updated);
        return updated;
    }

    public static CreditTier upgradeTier(CreditTier current) {
        return switch (current) {
            case BRONZE -> CreditTier.SILVER;
            case SILVER -> CreditTier.GOLD;
            case GOLD -> CreditTier.PLATINUM;
            case PLATINUM, DIAMOND -> CreditTier.DIAMOND;
        };
    }

    public static BigDecimal tierAllowanceLkr(CreditTier tier) {
        return switch (tier) {
            case BRONZE -> new BigDecimal("5000.00");
            case SILVER -> new BigDecimal("10000.00");
            case GOLD -> new BigDecimal("25000.00");
            case PLATINUM -> new BigDecimal("50000.00");
            case DIAMOND -> new BigDecimal("100000.00");
        };
    }
}
