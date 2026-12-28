package com.govipos.common.schemes;

import com.govipos.cashier.domain.model.CartItem;
import com.govipos.cashier.domain.model.Product;
import com.govipos.cashier.domain.model.Scheme;
import com.govipos.cashier.domain.model.Scheme.SchemeType;
import com.govipos.cashier.domain.port.ProductRepository;
import com.govipos.common.schemes.SchemeDao.SchemeProductTarget;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Shared business logic for managing agro-retail schemes (Branch Manager)
 * with specific product targeting (scheme_products join table) or category-wide fallback,
 * and automatically matching/applying schemes to products at checkout (Cashier).
 */
public class SchemeService {

    private final SchemeDao schemeDao;
    private final ProductRepository fallbackProductRepository;

    public SchemeService(SchemeDao schemeDao) {
        this(schemeDao, null);
    }

    public SchemeService(SchemeDao schemeDao, ProductRepository fallbackProductRepository) {
        this.schemeDao = Objects.requireNonNull(schemeDao);
        this.fallbackProductRepository = fallbackProductRepository;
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
     * Loads available products from SQLite products table, falling back to an optional
     * ProductRepository (e.g., HardcodedProductRepository) only when SQLite products is empty.
     */
    public List<Product> getAvailableProducts() throws SQLException {
        List<Product> dbProducts = schemeDao.findAllProducts();
        if (!dbProducts.isEmpty() || fallbackProductRepository == null) {
            return dbProducts;
        }
        return fallbackProductRepository.findAll();
    }

    /**
     * Loads available product categories by combining the central catalog base categories
     * with distinct categories present in available products (deduplicated case-insensitively).
     */
    public List<String> getAvailableProductCategories() throws SQLException {
        List<String> combined = new ArrayList<>();
        Set<String> seenLower = new LinkedHashSet<>();

        for (String baseCat : Scheme.DEFAULT_CATEGORIES) {
            addUniqueCategory(combined, seenLower, baseCat);
        }

        for (String dbCat : schemeDao.findDistinctProductCategories()) {
            addUniqueCategory(combined, seenLower, dbCat);
        }

        if (fallbackProductRepository != null && schemeDao.findAllProducts().isEmpty()) {
            for (Product product : fallbackProductRepository.findAll()) {
                addUniqueCategory(combined, seenLower, product.category());
            }
        }

        return List.copyOf(combined);
    }

    /**
     * Searches available products narrowed by optional multi-select categories and keyword tokens
     * matching name, barcode, batch number, product ID, or category.
     */
    public List<Product> searchProducts(String query, Set<String> selectedCategories) throws SQLException {
        List<Product> all = getAvailableProducts();
        String trimmedQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String[] tokens = trimmedQuery.isEmpty() ? new String[0] : trimmedQuery.split("\\s+");

        boolean filterByCategory = selectedCategories != null && !selectedCategories.isEmpty();
        List<Product> results = new ArrayList<>();

        for (Product product : all) {
            if (filterByCategory && !matchesAnyCategory(product.category(), selectedCategories)) {
                continue;
            }
            if (tokens.length > 0 && !matchesAllTokens(product, tokens)) {
                continue;
            }
            results.add(product);
        }
        return results;
    }

    public List<SchemeProductTarget> getSchemeTargetProducts(String schemeId) throws SQLException {
        if (schemeId == null || schemeId.isBlank()) {
            return List.of();
        }
        return schemeDao.findTargetProducts(schemeId);
    }

    public Scheme createScheme(
            String name,
            SchemeType schemeType,
            String rawValue,
            String applicableTo,
            String validUntil
    ) throws SQLException {
        return createScheme(name, schemeType, rawValue, applicableTo, validUntil, List.of());
    }

    public Scheme createScheme(
            String name,
            SchemeType schemeType,
            String rawValue,
            String applicableTo,
            String validUntil,
            List<Product> selectedProducts
    ) throws SQLException {
        String cleanName = validateRequired(name, "Scheme Name");
        Objects.requireNonNull(schemeType, "Scheme Type is required");
        String cleanDuration = validateRequired(validUntil, "Duration (Valid Until)");
        BigDecimal numericValue = parseSchemeValue(schemeType, rawValue);

        List<SchemeProductTarget> targets = toUniqueTargets(selectedProducts);
        String cleanApplicableTo = targets.isEmpty()
                ? validateRequired(applicableTo, "Applicable To category or product")
                : formatTargetSummary(targets);

        String schemeId = "SCH-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        BigDecimal controlledPrice = schemeType == SchemeType.CONTROLLED_PRICE ? numericValue : null;
        String conditionDesc = buildConditionDescription(schemeType, numericValue, cleanApplicableTo);

        Scheme scheme = new Scheme(
                schemeId,
                cleanName,
                schemeType,
                numericValue,
                cleanApplicableTo,
                conditionDesc,
                "Ministry of Agriculture / Branch",
                cleanDuration,
                controlledPrice,
                BigDecimal.ZERO,
                true,
                false
        );
        schemeDao.saveScheme(scheme);
        schemeDao.replaceTargetProducts(schemeId, targets);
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
        return updateScheme(existing, name, schemeType, rawValue, applicableTo, validUntil, null);
    }

    public Scheme updateScheme(
            Scheme existing,
            String name,
            SchemeType schemeType,
            String rawValue,
            String applicableTo,
            String validUntil,
            List<Product> selectedProducts
    ) throws SQLException {
        Objects.requireNonNull(existing, "Existing scheme is required");
        String cleanName = validateRequired(name, "Scheme Name");
        Objects.requireNonNull(schemeType, "Scheme Type is required");
        String cleanDuration = validateRequired(validUntil, "Duration (Valid Until)");
        BigDecimal numericValue = parseSchemeValue(schemeType, rawValue);

        boolean replaceTargets = selectedProducts != null;
        List<SchemeProductTarget> targets = replaceTargets
                ? toUniqueTargets(selectedProducts)
                : schemeDao.findTargetProducts(existing.schemeId());

        String cleanApplicableTo = targets.isEmpty()
                ? validateRequired(applicableTo, "Applicable To category or product")
                : formatTargetSummary(targets);

        BigDecimal controlledPrice = schemeType == SchemeType.CONTROLLED_PRICE ? numericValue : null;
        String conditionDesc = buildConditionDescription(schemeType, numericValue, cleanApplicableTo);

        Scheme updated = new Scheme(
                existing.schemeId(),
                cleanName,
                schemeType,
                numericValue,
                cleanApplicableTo,
                conditionDesc,
                existing.authority(),
                cleanDuration,
                controlledPrice,
                existing.discountAmount(),
                existing.active(),
                existing.deleted()
        );
        schemeDao.saveScheme(updated);
        if (replaceTargets) {
            schemeDao.replaceTargetProducts(existing.schemeId(), targets);
        }
        return updated;
    }

    public boolean deleteScheme(String schemeId) throws SQLException {
        return schemeDao.softDeleteScheme(schemeId);
    }

    /**
     * Finds the first active scheme matching a product:
     * 1) Explicit product.schemeId() match.
     * 2) Specific product targeting via scheme_products (by product_id or barcode).
     *    If a scheme has rows in scheme_products, it ONLY applies to those linked products
     *    and never leaks onto unrelated products in the same category.
     * 3) Category-wide match only for schemes that have NO rows in scheme_products.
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
            if (!s.active() || s.deleted()) {
                continue;
            }
            List<SchemeProductTarget> targets = loadTargetsSafely(s.schemeId());
            if (!targets.isEmpty()) {
                if (matchesAnyTargetProduct(product, targets)) {
                    return Optional.of(s);
                }
                // Product-specific scheme: do not fall back to category matching
                continue;
            }
            if (categoryMatches(product.category(), s.applicableTo())) {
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
        String p = productCategory.trim().toLowerCase(Locale.ROOT);
        String s = schemeApplicableTo.trim().toLowerCase(Locale.ROOT);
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

    private List<SchemeProductTarget> loadTargetsSafely(String schemeId) {
        try {
            return schemeDao.findTargetProducts(schemeId);
        } catch (SQLException ex) {
            return List.of();
        }
    }

    private static boolean matchesAnyTargetProduct(Product product, List<SchemeProductTarget> targets) {
        for (SchemeProductTarget target : targets) {
            if (product.productId() != null && product.productId().equalsIgnoreCase(target.productId())) {
                return true;
            }
            if (product.barcode() != null && !product.barcode().isBlank()
                    && target.barcode() != null && !target.barcode().isBlank()
                    && product.barcode().equalsIgnoreCase(target.barcode())) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesAnyCategory(String productCategory, Set<String> selectedCategories) {
        for (String selected : selectedCategories) {
            if (categoryMatches(productCategory, selected)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesAllTokens(Product product, String[] tokens) {
        String haystack = (
                safe(product.name()) + " "
                + safe(product.barcode()) + " "
                + safe(product.batchNo()) + " "
                + safe(product.productId()) + " "
                + safe(product.category())
        ).toLowerCase(Locale.ROOT);
        for (String token : tokens) {
            if (!haystack.contains(token)) {
                return false;
            }
        }
        return true;
    }

    private static List<SchemeProductTarget> toUniqueTargets(List<Product> products) {
        if (products == null || products.isEmpty()) {
            return List.of();
        }
        Map<String, SchemeProductTarget> unique = new LinkedHashMap<>();
        for (Product product : products) {
            if (product != null && product.productId() != null && !product.productId().isBlank()) {
                unique.putIfAbsent(
                        product.productId().trim(),
                        new SchemeProductTarget(product.productId().trim(), safe(product.name()), safe(product.barcode()))
                );
            }
        }
        return List.copyOf(unique.values());
    }

    private static String formatTargetSummary(List<SchemeProductTarget> targets) {
        if (targets.size() == 1) {
            String singleName = targets.get(0).productName();
            return singleName.isBlank() ? targets.get(0).productId() : singleName;
        }
        return targets.size() + " Products";
    }

    private static void addUniqueCategory(List<String> combined, Set<String> seenLower, String rawCategory) {
        if (rawCategory != null && !rawCategory.isBlank()) {
            String trimmed = rawCategory.trim();
            if (seenLower.add(trimmed.toLowerCase(Locale.ROOT))) {
                combined.add(trimmed);
            }
        }
    }

    private static String safe(String text) {
        return text == null ? "" : text.trim();
    }

    private static String buildConditionDescription(SchemeType type, BigDecimal value, String targetLabel) {
        if (type == SchemeType.CONTROLLED_QUANTITY) {
            String qty = value.stripTrailingZeros().scale() <= 0
                    ? value.toBigInteger().toString()
                    : value.stripTrailingZeros().toPlainString();
            return "Max purchase quantity: " + qty + " units • Applicable to " + targetLabel;
        }
        String price = new DecimalFormat("#,##0.00").format(value.setScale(2, RoundingMode.HALF_UP));
        return "Maximum retail price Rs. " + price + " • Applicable to " + targetLabel;
    }

    private static String validateRequired(String input, String fieldLabel) {
        if (input == null || input.trim().isEmpty()) {
            throw new IllegalArgumentException(fieldLabel + " is required");
        }
        return input.trim();
    }
}
