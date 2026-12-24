package com.govipos.cashier.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Calculated pricing breakdown for a single checkout line item after applying any valid scheme (LKR).
 */
public record CheckoutLineSummary(
        CartItem cartItem,
        BigDecimal originalUnitPrice,
        BigDecimal originalLineTotal,
        BigDecimal effectiveUnitPrice,
        BigDecimal discountApplied,
        BigDecimal finalLineTotal
) {
    public CheckoutLineSummary {
        Objects.requireNonNull(cartItem, "Cart item is required");
        originalUnitPrice = normalizeMoney(originalUnitPrice);
        originalLineTotal = normalizeMoney(originalLineTotal);
        effectiveUnitPrice = normalizeMoney(effectiveUnitPrice);
        discountApplied = normalizeMoney(discountApplied).max(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        finalLineTotal = normalizeMoney(finalLineTotal);
    }

    public String appliedSchemeId() {
        return cartItem.appliedScheme() != null ? cartItem.appliedScheme().schemeId() : null;
    }

    public String appliedSchemeName() {
        return cartItem.appliedScheme() != null ? cartItem.appliedScheme().name() : null;
    }

    public boolean hasDiscount() {
        return discountApplied.compareTo(BigDecimal.ZERO) > 0;
    }

    public boolean requiresApproval() {
        return cartItem.requiresApproval();
    }

    private static BigDecimal normalizeMoney(BigDecimal value) {
        return (value != null ? value : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }
}
