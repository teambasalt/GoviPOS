package com.govipos.cashier.domain.model;

import com.govipos.cashier.domain.model.SaleTransaction.TransactionMode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Immutable summary of the calculated checkout bill after applying valid government schemes
 * and computing credit/cash payment allocations without double-counting the grand total (LKR).
 */
public record CheckoutBillSummary(
        List<CheckoutLineSummary> lines,
        int distinctItemCount,
        int totalQuantity,
        BigDecimal subtotalBeforeDiscount,
        BigDecimal totalSchemeDiscount,
        BigDecimal grandTotal,
        TransactionMode transactionMode,
        BigDecimal creditAmount,
        BigDecimal remainingPayable,
        boolean creditSufficient,
        boolean hasPendingApprovals,
        List<String> appliedSchemeIds
) {
    private static final BigDecimal ZERO_LKR = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    public CheckoutBillSummary {
        lines = lines != null ? List.copyOf(lines) : List.of();
        subtotalBeforeDiscount = normalizeMoney(subtotalBeforeDiscount);
        totalSchemeDiscount = normalizeMoney(totalSchemeDiscount);
        grandTotal = normalizeMoney(grandTotal);
        transactionMode = transactionMode != null ? transactionMode : TransactionMode.CASH;
        creditAmount = normalizeMoney(creditAmount);
        remainingPayable = normalizeMoney(remainingPayable);
        appliedSchemeIds = appliedSchemeIds != null ? List.copyOf(appliedSchemeIds) : List.of();
    }

    public static CheckoutBillSummary empty(TransactionMode mode) {
        TransactionMode safeMode = mode != null ? mode : TransactionMode.CASH;
        return new CheckoutBillSummary(
                List.of(),
                0,
                0,
                ZERO_LKR,
                ZERO_LKR,
                ZERO_LKR,
                safeMode,
                ZERO_LKR,
                ZERO_LKR,
                true,
                false,
                List.of()
        );
    }

    public boolean isEmpty() {
        return lines.isEmpty();
    }

    public boolean hasSchemeDiscount() {
        return totalSchemeDiscount.compareTo(BigDecimal.ZERO) > 0;
    }

    public List<CartItem> toCalculatedCartItems() {
        return lines.stream().map(CheckoutLineSummary::cartItem).toList();
    }

    private static BigDecimal normalizeMoney(BigDecimal value) {
        return (value != null ? value : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }
}
