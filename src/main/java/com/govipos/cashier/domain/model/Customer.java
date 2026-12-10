package com.govipos.cashier.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Customer profile and agro-retail credit tier allowance (all monetary values in LKR).
 */
public record Customer(
        String customerId,
        String name,
        String phone,
        String regNo,
        CreditTier creditTier,
        BigDecimal creditLimit,
        BigDecimal creditUsed,
        BigDecimal repaidAmount,
        CreditStatus creditStatus,
        boolean deleted
) {
    public enum CreditTier {
        BRONZE("Bronze Tier"),
        SILVER("Silver Tier"),
        GOLD("Gold Tier"),
        PLATINUM("Platinum Tier"),
        DIAMOND("Diamond Tier");

        private final String displayName;

        CreditTier(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }
    }

    public enum CreditStatus {
        PAYMENT_DUE, PAYMENT_COMPLETE, DEFAULT
    }

    public Customer(
            String customerId,
            String name,
            String phone,
            CreditTier creditTier,
            BigDecimal creditLimit,
            BigDecimal creditUsed,
            CreditStatus creditStatus
    ) {
        this(customerId, name, phone, "", creditTier, creditLimit, creditUsed, BigDecimal.ZERO, creditStatus, false);
    }

    public Customer(
            String customerId,
            String name,
            String phone,
            String regNo,
            CreditTier creditTier,
            BigDecimal creditLimit,
            BigDecimal creditUsed,
            BigDecimal repaidAmount,
            CreditStatus creditStatus
    ) {
        this(customerId, name, phone, regNo, creditTier, creditLimit, creditUsed, repaidAmount, creditStatus, false);
    }

    /**
     * Remaining credit points available in the current tier for new credit purchases.
     */
    public BigDecimal availableCredit() {
        if (creditLimit == null || creditUsed == null) {
            return BigDecimal.ZERO;
        }
        return creditLimit.subtract(creditUsed).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Outstanding unpaid balance from credit sales in the current tier (creditUsed - repaidAmount).
     */
    public BigDecimal repaymentsDue() {
        if (creditUsed == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal repaid = repaidAmount != null ? repaidAmount : BigDecimal.ZERO;
        return creditUsed.subtract(repaid).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Remaining repayment required in the current tier to reach the next tier threshold.
     */
    public BigDecimal remainingToUpgrade() {
        if (creditLimit == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal repaid = repaidAmount != null ? repaidAmount : BigDecimal.ZERO;
        return creditLimit.subtract(repaid).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Progression bar fraction (0.0 to 1.0) based on (currently repaid / total tier limit).
     */
    public double tierProgressFraction() {
        if (creditLimit == null || creditLimit.compareTo(BigDecimal.ZERO) <= 0 || repaidAmount == null) {
            return 0.0;
        }
        double fraction = repaidAmount.divide(creditLimit, 4, RoundingMode.HALF_UP).doubleValue();
        return Math.max(0.0, Math.min(1.0, fraction));
    }

    public int tierProgressPercent() {
        return (int) Math.round(tierProgressFraction() * 100.0);
    }
}
