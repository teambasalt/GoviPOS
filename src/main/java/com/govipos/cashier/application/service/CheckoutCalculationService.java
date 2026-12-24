package com.govipos.cashier.application.service;

import com.govipos.cashier.domain.model.CartItem;
import com.govipos.cashier.domain.model.CheckoutBillSummary;
import com.govipos.cashier.domain.model.CheckoutLineSummary;
import com.govipos.cashier.domain.model.Customer;
import com.govipos.cashier.domain.model.Customer.CreditStatus;
import com.govipos.cashier.domain.model.Product;
import com.govipos.cashier.domain.model.SaleTransaction.TransactionMode;
import com.govipos.cashier.domain.model.Scheme;
import com.govipos.cashier.domain.model.Scheme.SchemeType;
import com.govipos.cashier.domain.port.ProductRepository;
import com.govipos.common.schemes.SchemeService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Application service for calculating checkout line totals, scheme discounts, and the final
 * cashier bill by delegating scheme matching and pricing rules to the shared {@link SchemeService}.
 */
public class CheckoutCalculationService {

    private static final BigDecimal ZERO_LKR = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private static final List<DateTimeFormatter> VALID_UNTIL_FORMATTERS = List.of(
            DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH),
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("M/d/yyyy", Locale.ENGLISH)
    );

    private final SchemeService schemeService;
    private final ProductRepository productRepository;
    private final Clock clock;

    public CheckoutCalculationService(SchemeService schemeService) {
        this(schemeService, null, Clock.systemDefaultZone());
    }

    public CheckoutCalculationService(SchemeService schemeService, ProductRepository productRepository) {
        this(schemeService, productRepository, Clock.systemDefaultZone());
    }

    public CheckoutCalculationService(
            SchemeService schemeService,
            ProductRepository productRepository,
            Clock clock
    ) {
        this.schemeService = Objects.requireNonNull(schemeService, "SchemeService is required");
        this.productRepository = productRepository;
        this.clock = Objects.requireNonNull(clock, "Clock is required");
    }

    /**
     * Loads currently active schemes from the shared SchemeService and filters out expired entries.
     */
    public List<Scheme> loadValidActiveSchemes() throws SQLException {
        return filterValidActiveSchemes(schemeService.getActiveSchemes());
    }

    /**
     * Filters candidate schemes to those that are active, not soft-deleted, and not expired as of today.
     */
    public List<Scheme> filterValidActiveSchemes(List<Scheme> candidateSchemes) {
        if (candidateSchemes == null || candidateSchemes.isEmpty()) {
            return List.of();
        }
        LocalDate today = LocalDate.now(clock);
        List<Scheme> valid = new ArrayList<>();
        for (Scheme scheme : candidateSchemes) {
            if (isSchemeValidOn(scheme, today)) {
                valid.add(scheme);
            }
        }
        return List.copyOf(valid);
    }

    /**
     * Checks whether a scheme is active, non-deleted, and has a validUntil date on or after {@code date}.
     */
    public boolean isSchemeValidOn(Scheme scheme, LocalDate date) {
        if (scheme == null || !scheme.active() || scheme.deleted() || date == null) {
            return false;
        }
        LocalDate validUntil = parseValidUntilDate(scheme.validUntil());
        return validUntil != null && !validUntil.isBefore(date);
    }

    /**
     * Looks up a product by batch number from the repository and calculates its scheme-adjusted line summary.
     */
    public CheckoutLineSummary calculateLineByBatchNo(
            String batchNo,
            int quantity,
            List<Scheme> activeSchemes
    ) {
        if (productRepository == null) {
            throw new IllegalStateException("ProductRepository is required for batch lookup");
        }
        Product product = productRepository.findByBatchNo(batchNo)
                .orElseThrow(() -> new IllegalArgumentException("Product batch not found: " + batchNo));
        return calculateLine(product, quantity, activeSchemes);
    }

    /**
     * Looks up a product by barcode or batch number from the repository and calculates its line summary.
     */
    public CheckoutLineSummary calculateLineByCode(
            String barcodeOrBatchNo,
            int quantity,
            List<Scheme> activeSchemes
    ) {
        if (productRepository == null) {
            throw new IllegalStateException("ProductRepository is required for product lookup");
        }
        Product product = productRepository.findByBarcodeOrBatchNo(barcodeOrBatchNo)
                .orElseThrow(() -> new IllegalArgumentException("Product not found for code: " + barcodeOrBatchNo));
        return calculateLine(product, quantity, activeSchemes);
    }

    /**
     * Calculates a single checkout line item by delegating scheme matching and pricing rules to
     * {@link SchemeService#buildCartItemWithAutoScheme(Product, int, List)}.
     */
    public CheckoutLineSummary calculateLine(
            Product product,
            int quantity,
            List<Scheme> activeSchemes
    ) {
        Objects.requireNonNull(product, "Product is required");
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be greater than zero");
        }
        if (product.unitPrice() == null || product.unitPrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Product unit price must be non-negative");
        }

        Product authoritativeProduct = resolveAuthoritativeProduct(product);
        List<Scheme> validSchemes = filterValidActiveSchemes(activeSchemes);
        CartItem pricedItem = schemeService.buildCartItemWithAutoScheme(
                authoritativeProduct, quantity, validSchemes
        );
        return toLineSummary(pricedItem);
    }

    /**
     * Recalculates an existing cart item against valid active schemes while preserving its
     * restricted-product approval status and approver identity.
     */
    public CheckoutLineSummary recalculateCartItem(CartItem existingItem, List<Scheme> activeSchemes) {
        Objects.requireNonNull(existingItem, "Cart item is required");
        Objects.requireNonNull(existingItem.product(), "Cart item product is required");
        if (existingItem.quantity() <= 0) {
            throw new IllegalArgumentException("Quantity must be greater than zero");
        }

        Product authoritativeProduct = resolveAuthoritativeProduct(existingItem.product());
        List<Scheme> validSchemes = filterValidActiveSchemes(activeSchemes);
        CartItem repriced = schemeService.buildCartItemWithAutoScheme(
                authoritativeProduct, existingItem.quantity(), validSchemes
        );

        boolean preservedApproved = !authoritativeProduct.restricted() || existingItem.approved();
        String preservedApprovedBy = authoritativeProduct.restricted() ? existingItem.approvedBy() : null;

        CartItem updatedItem = new CartItem(
                repriced.product(),
                repriced.appliedScheme(),
                repriced.quantity(),
                repriced.unitPrice(),
                repriced.totalPrice(),
                preservedApproved,
                preservedApprovedBy
        );
        return toLineSummary(updatedItem);
    }

    /**
     * Calculates the complete checkout bill using active schemes loaded from the shared database.
     */
    public CheckoutBillSummary calculateBill(
            List<CartItem> cartItems,
            TransactionMode transactionMode,
            Customer selectedCustomer
    ) throws SQLException {
        return calculateBill(cartItems, schemeService.getActiveSchemes(), transactionMode, selectedCustomer);
    }

    /**
     * Calculates the complete checkout bill for the given cart items, active schemes, transaction mode,
     * and selected customer. Re-applies valid schemes through {@link SchemeService} so totals remain
     * accurate whenever products, quantities, schemes, or customer credit state change.
     */
    public CheckoutBillSummary calculateBill(
            List<CartItem> cartItems,
            List<Scheme> activeSchemes,
            TransactionMode transactionMode,
            Customer selectedCustomer
    ) {
        TransactionMode safeMode = transactionMode != null ? transactionMode : TransactionMode.CASH;
        if (cartItems == null || cartItems.isEmpty()) {
            return CheckoutBillSummary.empty(safeMode);
        }

        List<Scheme> validSchemes = filterValidActiveSchemes(activeSchemes);
        List<CheckoutLineSummary> lineSummaries = new ArrayList<>(cartItems.size());
        Map<String, Integer> controlledQtyTotals = new LinkedHashMap<>();
        Set<String> appliedSchemeIds = new LinkedHashSet<>();

        BigDecimal subtotalBeforeDiscount = ZERO_LKR;
        BigDecimal totalSchemeDiscount = ZERO_LKR;
        BigDecimal grandTotal = ZERO_LKR;
        int totalQuantity = 0;
        boolean hasPendingApprovals = false;

        for (CartItem item : cartItems) {
            CheckoutLineSummary line = recalculateCartItem(item, validSchemes);
            lineSummaries.add(line);

            subtotalBeforeDiscount = subtotalBeforeDiscount.add(line.originalLineTotal());
            totalSchemeDiscount = totalSchemeDiscount.add(line.discountApplied());
            grandTotal = grandTotal.add(line.finalLineTotal());
            totalQuantity += line.cartItem().quantity();

            if (line.requiresApproval()) {
                hasPendingApprovals = true;
            }

            Scheme applied = line.cartItem().appliedScheme();
            if (applied != null) {
                appliedSchemeIds.add(applied.schemeId());
                if (applied.schemeType() == SchemeType.CONTROLLED_QUANTITY) {
                    int accumulated = controlledQtyTotals.merge(
                            applied.schemeId(), line.cartItem().quantity(), Integer::sum
                    );
                    int maxAllowed = applied.schemeValue().setScale(0, RoundingMode.FLOOR).intValue();
                    if (accumulated > maxAllowed) {
                        throw new IllegalStateException("Total quantity (" + accumulated
                                + ") exceeds scheme limit (" + maxAllowed + " max) under '"
                                + applied.name() + "'");
                    }
                }
            }
        }

        subtotalBeforeDiscount = subtotalBeforeDiscount.setScale(2, RoundingMode.HALF_UP);
        totalSchemeDiscount = totalSchemeDiscount.setScale(2, RoundingMode.HALF_UP);
        grandTotal = grandTotal.setScale(2, RoundingMode.HALF_UP);

        BigDecimal creditAmount = ZERO_LKR;
        BigDecimal remainingPayable = grandTotal;
        boolean creditSufficient = true;

        if (safeMode == TransactionMode.CREDIT) {
            boolean customerEligible = selectedCustomer != null
                    && !selectedCustomer.deleted()
                    && selectedCustomer.creditStatus() != CreditStatus.DEFAULT;
            if (customerEligible) {
                BigDecimal availableCredit = selectedCustomer.availableCredit();
                creditAmount = grandTotal.min(availableCredit).setScale(2, RoundingMode.HALF_UP);
                remainingPayable = grandTotal.subtract(creditAmount)
                        .max(ZERO_LKR)
                        .setScale(2, RoundingMode.HALF_UP);
                creditSufficient = grandTotal.compareTo(availableCredit) <= 0;
            } else {
                creditAmount = ZERO_LKR;
                remainingPayable = grandTotal;
                creditSufficient = false;
            }
        }

        return new CheckoutBillSummary(
                lineSummaries,
                lineSummaries.size(),
                totalQuantity,
                subtotalBeforeDiscount,
                totalSchemeDiscount,
                grandTotal,
                safeMode,
                creditAmount,
                remainingPayable,
                creditSufficient,
                hasPendingApprovals,
                new ArrayList<>(appliedSchemeIds)
        );
    }

    /**
     * Parses scheme validity dates stored in Branch Manager or ISO formats.
     */
    public static LocalDate parseValidUntilDate(String rawDate) {
        if (rawDate == null || rawDate.isBlank()) {
            return null;
        }
        String trimmed = rawDate.trim();
        for (DateTimeFormatter formatter : VALID_UNTIL_FORMATTERS) {
            try {
                return LocalDate.parse(trimmed, formatter);
            } catch (DateTimeParseException ignored) {
                // try next supported format
            }
        }
        return null;
    }

    private Product resolveAuthoritativeProduct(Product candidate) {
        if (productRepository == null || candidate == null) {
            return candidate;
        }
        Optional<Product> stored = productRepository.findById(candidate.productId());
        if (stored.isEmpty() && candidate.batchNo() != null && !candidate.batchNo().isBlank()) {
            stored = productRepository.findByBatchNo(candidate.batchNo());
        }
        return stored.orElse(candidate);
    }

    private static CheckoutLineSummary toLineSummary(CartItem item) {
        BigDecimal originalUnitPrice = item.product().unitPrice().setScale(2, RoundingMode.HALF_UP);
        BigDecimal originalLineTotal = originalUnitPrice
                .multiply(BigDecimal.valueOf(item.quantity()))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal effectiveUnitPrice = item.unitPrice().setScale(2, RoundingMode.HALF_UP);
        BigDecimal finalLineTotal = item.totalPrice().setScale(2, RoundingMode.HALF_UP);
        BigDecimal discountApplied = originalLineTotal.subtract(finalLineTotal)
                .max(ZERO_LKR)
                .setScale(2, RoundingMode.HALF_UP);

        return new CheckoutLineSummary(
                item,
                originalUnitPrice,
                originalLineTotal,
                effectiveUnitPrice,
                discountApplied,
                finalLineTotal
        );
    }
}
