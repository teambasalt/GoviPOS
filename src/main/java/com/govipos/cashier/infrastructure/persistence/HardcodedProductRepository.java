package com.govipos.cashier.infrastructure.persistence;

import com.govipos.cashier.domain.model.Product;
import com.govipos.cashier.domain.port.ProductRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Temporary in-memory hardcoded product table for testing Cashier checkout mechanisms
 * (product search by name, batch/barcode lookup, stock validation, scheme calculation,
 * and restricted-item flags) until the central product database integration is complete.
 *
 * <p>Implements {@link ProductRepository} so the service and UI layers can switch cleanly
 * to {@link ProductDao} or a backend-backed repository without structural changes.
 */
public class HardcodedProductRepository implements ProductRepository {

    private record CatalogEntry(Product product, int availableStock) {}

    private final Map<String, CatalogEntry> catalogById = new LinkedHashMap<>();

    public HardcodedProductRepository() {
        seedDefaultProducts();
    }

    private void seedDefaultProducts() {
        register(new Product(
                "PROD-001", "890100100001", "BATCH-UR-2026A",
                "Urea 46% Nitrogen Fertilizer 50kg", "Fertilizers", "bag",
                new BigDecimal("1800.00"), false, null
        ), 45);
        register(new Product(
                "PROD-002", "890100100002", "BATCH-TSP-2026B",
                "Triple Super Phosphate (TSP) 50kg", "Fertilizers", "bag",
                new BigDecimal("2250.00"), false, null
        ), 30);
        register(new Product(
                "PROD-003", "890100100003", "BATCH-MOP-2026C",
                "Muriate of Potash (MOP) 25kg", "Fertilizers", "bag",
                new BigDecimal("1950.00"), false, null
        ), 20);
        register(new Product(
                "PROD-004", "890100200004", "BATCH-SD-2026A",
                "Certified BG-352 Paddy Seeds 5kg", "Seeds", "pack",
                new BigDecimal("650.00"), false, null
        ), 60);
        register(new Product(
                "PROD-005", "890100200005", "BATCH-SD-2026B",
                "Hybrid Maize Seed Pack 2kg", "Seeds", "pack",
                new BigDecimal("1150.00"), false, null
        ), 25);
        register(new Product(
                "PROD-006", "890100300006", "BATCH-PS-2026A",
                "Abamectin Crop Protector 500ml", "Pesticides", "bottle",
                new BigDecimal("1450.00"), true, null
        ), 12);
        register(new Product(
                "PROD-007", "890100400007", "BATCH-HB-2026A",
                "Selective Paddy Herbicide 1L", "Herbicides", "bottle",
                new BigDecimal("1650.00"), true, null
        ), 10);
        register(new Product(
                "PROD-008", "890100500008", "BATCH-IN-2026A",
                "Imidacloprid Systemic Insecticide 250ml", "Insecticides", "bottle",
                new BigDecimal("980.00"), true, null
        ), 15);
        register(new Product(
                "PROD-009", "890100600009", "BATCH-ORG-2026A",
                "Organic Vermicompost Enriched 20kg", "Organic Amendments", "bag",
                new BigDecimal("850.00"), false, null
        ), 50);
    }

    private void register(Product product, int availableStock) {
        catalogById.put(product.productId(), new CatalogEntry(product, Math.max(0, availableStock)));
    }

    @Override
    public Optional<Product> findById(String productId) {
        if (productId == null || productId.isBlank()) {
            return Optional.empty();
        }
        CatalogEntry entry = catalogById.get(productId.trim());
        return entry != null ? Optional.of(entry.product()) : Optional.empty();
    }

    @Override
    public Optional<Product> findByBatchNo(String batchNo) {
        if (batchNo == null || batchNo.isBlank()) {
            return Optional.empty();
        }
        String needle = batchNo.trim();
        return catalogById.values().stream()
                .map(CatalogEntry::product)
                .filter(p -> p.batchNo().equalsIgnoreCase(needle))
                .findFirst();
    }

    @Override
    public Optional<Product> findByBarcode(String barcode) {
        if (barcode == null || barcode.isBlank()) {
            return Optional.empty();
        }
        String needle = barcode.trim();
        return catalogById.values().stream()
                .map(CatalogEntry::product)
                .filter(p -> p.barcode().equalsIgnoreCase(needle))
                .findFirst();
    }

    @Override
    public Optional<Product> findByBarcodeOrBatchNo(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        String needle = code.trim();
        return catalogById.values().stream()
                .map(CatalogEntry::product)
                .filter(p -> p.barcode().equalsIgnoreCase(needle) || p.batchNo().equalsIgnoreCase(needle))
                .findFirst();
    }

    @Override
    public List<Product> searchByNameOrCode(String query) {
        if (query == null || query.isBlank()) {
            return findAll();
        }
        String needle = query.trim().toLowerCase(Locale.ENGLISH);
        List<Product> matches = new ArrayList<>();
        for (CatalogEntry entry : catalogById.values()) {
            Product p = entry.product();
            if (p.name().toLowerCase(Locale.ENGLISH).contains(needle)
                    || p.batchNo().toLowerCase(Locale.ENGLISH).contains(needle)
                    || p.barcode().toLowerCase(Locale.ENGLISH).contains(needle)
                    || p.category().toLowerCase(Locale.ENGLISH).contains(needle)) {
                matches.add(p);
            }
        }
        matches.sort(Comparator
                .comparing((Product p) -> !(p.name().toLowerCase(Locale.ENGLISH).startsWith(needle)
                        || p.batchNo().toLowerCase(Locale.ENGLISH).startsWith(needle)))
                .thenComparing(Product::name, String.CASE_INSENSITIVE_ORDER));
        return matches;
    }

    @Override
    public int getAvailableStock(String productId) {
        if (productId == null || productId.isBlank()) {
            return 0;
        }
        CatalogEntry entry = catalogById.get(productId.trim());
        return entry != null ? entry.availableStock() : 0;
    }

    @Override
    public List<Product> findAll() {
        return catalogById.values().stream()
                .map(CatalogEntry::product)
                .sorted(Comparator.comparing(Product::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Override
    public void saveProduct(Product product) {
        Objects.requireNonNull(product, "Product is required");
        int existingStock = getAvailableStock(product.productId());
        catalogById.put(product.productId(), new CatalogEntry(product, existingStock > 0 ? existingStock : 25));
    }

    public void saveProductWithStock(Product product, int availableStock) {
        Objects.requireNonNull(product, "Product is required");
        if (availableStock < 0) {
            throw new IllegalArgumentException("Available stock cannot be negative");
        }
        catalogById.put(product.productId(), new CatalogEntry(product, availableStock));
    }
}
