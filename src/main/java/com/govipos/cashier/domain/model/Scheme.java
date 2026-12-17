package com.govipos.cashier.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.util.List;

/**
 * Government or branch-defined agro-retail Controlled Price / Controlled Quantity scheme (LKR).
 */
public record Scheme(
        String schemeId,
        String name,
        SchemeType schemeType,
        BigDecimal schemeValue,
        String applicableTo,
        String conditionDesc,
        String authority,
        String validUntil,
        BigDecimal controlledPrice,
        BigDecimal discountAmount,
        boolean active,
        boolean deleted
) {
    public static final List<String> DEFAULT_CATEGORIES = List.of(
            "Fertilizers",
            "Pesticides",
            "Insecticides",
            "Herbicides",
            "Seeds"
    );

    public enum SchemeType {
        CONTROLLED_PRICE("Controlled Price"),
        CONTROLLED_QUANTITY("Controlled Quantity");

        private final String displayName;

        SchemeType(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }

        public static SchemeType fromDisplayName(String label) {
            for (SchemeType type : values()) {
                if (type.displayName.equalsIgnoreCase(label) || type.name().equalsIgnoreCase(label)) {
                    return type;
                }
            }
            return CONTROLLED_PRICE;
        }
    }

    /**
     * Backwards-compatible constructor for existing callers.
     */
    public Scheme(
            String schemeId,
            String name,
            String conditionDesc,
            String authority,
            String validUntil,
            BigDecimal controlledPrice,
            BigDecimal discountAmount,
            boolean active
    ) {
        this(
                schemeId,
                name,
                SchemeType.CONTROLLED_PRICE,
                controlledPrice != null ? controlledPrice : BigDecimal.ZERO,
                "Fertilizers",
                conditionDesc,
                authority,
                validUntil,
                controlledPrice,
                discountAmount,
                active,
                false
        );
    }

    public String formattedValue() {
        BigDecimal safe = schemeValue != null ? schemeValue : BigDecimal.ZERO;
        if (schemeType == SchemeType.CONTROLLED_QUANTITY) {
            String qtyText = safe.stripTrailingZeros().scale() <= 0
                    ? safe.toBigInteger().toString()
                    : safe.stripTrailingZeros().toPlainString();
            return qtyText + " Units Max";
        }
        return "Rs. " + new DecimalFormat("#,##0.00").format(safe.setScale(2, RoundingMode.HALF_UP));
    }

    public String rawEditableValue() {
        BigDecimal safe = schemeValue != null ? schemeValue : BigDecimal.ZERO;
        if (schemeType == SchemeType.CONTROLLED_QUANTITY && safe.stripTrailingZeros().scale() <= 0) {
            return safe.toBigInteger().toString();
        }
        return safe.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
