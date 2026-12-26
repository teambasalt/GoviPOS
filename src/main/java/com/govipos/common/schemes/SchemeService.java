package com.govipos.common.schemes;

import com.govipos.cashier.domain.model.CartItem;
import com.govipos.cashier.domain.model.Product;
import com.govipos.cashier.domain.model.Scheme;
import com.govipos.cashier.domain.model.Scheme.SchemeType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Shared business logic for managing agro-retail schemes (Branch Manager)
 * and automatically matching/applying schemes to products at checkout (Cashier).
 */
public class SchemeService {

    private final SchemeDao schemeDao;

    public SchemeService(SchemeDao schemeDao) {
        this.schemeDao = Objects.requireNonNull(schemeDao);
    }

    public List<Scheme> getActiveSchemes() throws SQLException {
        return schemeDao.findAllActive();
    }

    public List<Scheme> searchActiveSchemes(String query) throws SQLException {
        return schemeDao.searchActiveSchemes(query);
    }

    public int countActiveSchemes() throws SQLException {
        return schemeDao.countActiveSchemes();
    }

    /**
     * Loads available product categories by combining distinct categories from the local
     * products.category table column with the central catalog base categories (deduplicated case-insensitively).
     */
    public List<String> getAvailableProductCategories() throws SQLException {
        List<String> combined = new ArrayList<>();
        Set<String> seenLower = new LinkedHashSet<>();

        for (String baseCat : Scheme.DEFAULT_CATEGORIES) {
            if (baseCat != null && !baseCat.isBlank()) {
                String trimmed = baseCat.trim();
                if (seenLower.add(trimmed.toLowerCase(Locale.ROOT))) {
                    combined.add(trimmed);
                }
            }
        }

        for (String dbCat : schemeDao.findDistinctProductCategories()) {
            if (dbCat != null && !dbCat.isBlank()) {
                String trimmed = dbCat.trim();
                if (seenLower.add(trimmed.toLowerCase(Locale.ROOT))) {
                    combined.add(trimmed);
                }
            }
        }

        return List.copyOf(combined);
    }

    public Scheme createScheme(
            String name,
            SchemeType schemeType,
            String rawValue,
            String applicableTo,
            String validUntil
    ) throws SQLException {
        String cleanName = validateRequired(name, "Scheme Name");
        Objects.requireNonNull(schemeType, "Scheme Type is required");
        String cleanCategory = validateRequired(applicableTo, "Applicable To category");
        String cleanDuration = validateRequired(validUntil, "Duration (Valid Until)");
        BigDecimal numericValue = parseSchemeValue(schemeType, rawValue);

        String schemeId = "SCH-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        BigDecimal controlledPrice = schemeType == SchemeType.CONTROLLED_PRICE ? numericValue : null;
        String conditionDesc = buildConditionDescription(schemeType, numericValue, cleanCategory);

        Scheme scheme = new Scheme(
                schemeId,
                cleanName,
                schemeType,
                numericValue,
                cleanCategory,
                conditionDesc,
                "Ministry of Agriculture / Branch",
                cleanDuration,
                controlledPrice,
                BigDecimal.ZERO,
                true,
                false
        );
        schemeDao.saveScheme(scheme);
        return scheme;
    }

    public Scheme updateScheme(
            Scheme existing,
            String name,
            SchemeType schemeType,
            String rawValue,
            String applicableTo,
            String validUntil
    ) throws SQLException {
        Objects.requireNonNull(existing, "Existing scheme is required");
        String cleanName = validateRequired(name, "Scheme Name");
        Objects.requireNonNull(schemeType, "Scheme Type is required");
        String cleanCategory = validateRequired(applicableTo, "Applicable To category");
        String cleanDuration = validateRequired(validUntil, "Duration (Valid Until)");
        BigDecimal numericValue = parseSchemeValue(schemeType, rawValue);

        BigDecimal controlledPrice = schemeType == SchemeType.CONTROLLED_PRICE ? numericValue : null;
        String conditionDesc = buildConditionDescription(schemeType, numericValue, cleanCategory);

        Scheme updated = new Scheme(
                existing.schemeId(),
                cleanName,
                schemeType,
                numericValue,
                cleanCategory,
                conditionDesc,
                existing.authority(),
                cleanDuration,
                controlledPrice,
                existing.discountAmount(),
                existing.active(),
                existing.deleted()
        );
        schemeDao.saveScheme(updated);
        return updated;
    }

    public boolean deleteScheme(String schemeId) throws SQLException {
        return schemeDao.softDeleteScheme(schemeId);
    }

    /**
     * Finds the first active scheme matching a product (either by explicit schemeId or product category).
     */
    public Optional<Scheme> findApplicableScheme(Product product, List<Scheme> activeSchemes) {
        if (product == null || activeSchemes == null || activeSchemes.isEmpty()) {
            return Optional.empty();
        }
        if (product.schemeId() != null && !product.schemeId().isBlank()) {
            for (Scheme s : activeSchemes) {
                if (s.active() && !s.deleted() && product.schemeId().equals(s.schemeId())) {
                    return Optional.of(s);
                }
            }
        }
        for (Scheme s : activeSchemes) {
            if (s.active() && !s.deleted() && categoryMatches(product.category(), s.applicableTo())) {
                return Optional.of(s);
            }
        }
        return Optional.empty();
    }

    /**
     * Automatically applies any matching active scheme to a product when added to the Cashier checkout:
     * - CONTROLLED_PRICE: caps unit price to schemeValue if product's unitPrice exceeds schemeValue.
     * - CONTROLLED_QUANTITY: enforces maximum purchase quantity per customer.
     */
    public CartItem buildCartItemWithAutoScheme(Product product, int requestedQty, List<Scheme> activeSchemes) {
        Objects.requireNonNull(product, "Product is required");
        if (requestedQty <= 0) {
            throw new IllegalArgumentException("Quantity must be greater than zero");
        }
        Optional<Scheme> match = findApplicableScheme(product, activeSchemes);
        BigDecimal effectiveUnitPrice = product.unitPrice().setScale(2, RoundingMode.HALF_UP);
        Scheme applied = null;

        if (match.isPresent()) {
            Scheme scheme = match.get();
            applied = scheme;
            if (scheme.schemeType() == SchemeType.CONTROLLED_QUANTITY) {
                int maxAllowed = scheme.schemeValue().setScale(0, RoundingMode.FLOOR).intValue();
                if (requestedQty > maxAllowed) {
                    throw new IllegalStateException("Quantity exceeds scheme limit (" + maxAllowed
                            + " max) under '" + scheme.name() + "'");
                }
            } else if (scheme.schemeType() == SchemeType.CONTROLLED_PRICE) {
                if (effectiveUnitPrice.compareTo(scheme.schemeValue()) > 0) {
                    effectiveUnitPrice = scheme.schemeValue().setScale(2, RoundingMode.HALF_UP);
                }
            }
        }

        BigDecimal totalPrice = effectiveUnitPrice
                .multiply(BigDecimal.valueOf(requestedQty))
                .setScale(2, RoundingMode.HALF_UP);

        return new CartItem(
                product,
                applied,
                requestedQty,
                effectiveUnitPrice,
                totalPrice,
                !product.restricted(),
                null
        );
    }

    public static BigDecimal parseSchemeValue(SchemeType type, String rawInput) {
        if (rawInput == null || rawInput.isBlank()) {
            throw new IllegalArgumentException(type == SchemeType.CONTROLLED_PRICE
                    ? "Retail price value (LKR) is required"
                    : "Controlled quantity value is required");
        }
        String sanitized = rawInput.trim()
                .replaceAll("(?i)^rs\\.?", "")
                .replaceAll("(?i)^lkr", "")
                .replace(",", "")
                .trim();
        try {
            BigDecimal val = new BigDecimal(sanitized);
            if (val.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Value must be greater than zero");
            }
            return type == SchemeType.CONTROLLED_PRICE
                    ? val.setScale(2, RoundingMode.HALF_UP)
                    : val.stripTrailingZeros().scale() < 0
                            ? val.setScale(0, RoundingMode.UNNECESSARY)
                            : val;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(type == SchemeType.CONTROLLED_PRICE
                    ? "Enter a valid numeric retail price in LKR (e.g. 1450.00)"
                    : "Enter a valid numeric quantity limit (e.g. 12)");
        }
    }

    public static boolean categoryMatches(String productCategory, String schemeApplicableTo) {
        if (productCategory == null || schemeApplicableTo == null) {
            return false;
        }
        String p = productCategory.trim().toLowerCase();
        String s = schemeApplicableTo.trim().toLowerCase();
        if (p.equals(s) || p.contains(s) || s.contains(p)) {
            return true;
        }
        // Align with Inventory Manager's merged category labels
        if (s.equals("fertilizers") && p.contains("fertilizer")) {
            return true;
        }
        if ((s.equals("pesticides") || s.equals("insecticides") || s.equals("herbicides"))
                && (p.contains("crop protection") || p.contains("agrochemical"))) {
            return true;
        }
        return s.equals("seeds") && p.contains("seed");
    }

    private static String buildConditionDescription(SchemeType type, BigDecimal value, String category) {
        if (type == SchemeType.CONTROLLED_QUANTITY) {
            String qty = value.stripTrailingZeros().scale() <= 0
                    ? value.toBigInteger().toString()
                    : value.stripTrailingZeros().toPlainString();
            return "Max purchase quantity: " + qty + " units • Applicable to " + category;
        }
        String price = new DecimalFormat("#,##0.00").format(value.setScale(2, RoundingMode.HALF_UP));
        return "Maximum retail price Rs. " + price + " • Applicable to " + category;
    }

    private static String validateRequired(String input, String fieldLabel) {
        if (input == null || input.trim().isEmpty()) {
            throw new IllegalArgumentException(fieldLabel + " is required");
        }
        return input.trim();
    }
}
