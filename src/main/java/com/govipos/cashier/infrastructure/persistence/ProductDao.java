package com.govipos.cashier.infrastructure.persistence;

import com.govipos.cashier.domain.model.Product;
import com.govipos.cashier.domain.port.ProductRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * SQLite DAO for retrieving product catalog entries, unit prices, batch numbers, and linked schemes.
 */
public class ProductDao implements ProductRepository {

    private static final String SELECT_COLUMNS = """
            SELECT product_id, barcode, batch_no, name, category, unit_label,
                   unit_price, is_restricted, scheme_id
            FROM products
            """;

    private final DatabaseManager dbManager;

    public ProductDao(DatabaseManager dbManager) {
        this.dbManager = Objects.requireNonNull(dbManager, "DatabaseManager is required");
    }

    @Override
    public Optional<Product> findById(String productId) {
        if (productId == null || productId.isBlank()) {
            return Optional.empty();
        }
        String sql = SELECT_COLUMNS + " WHERE product_id = ?";
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, productId.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to load product by ID: " + productId, e);
        }
    }

    @Override
    public Optional<Product> findByBatchNo(String batchNo) {
        if (batchNo == null || batchNo.isBlank()) {
            return Optional.empty();
        }
        String sql = SELECT_COLUMNS + " WHERE LOWER(batch_no) = LOWER(?) LIMIT 1";
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, batchNo.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to load product by batch number: " + batchNo, e);
        }
    }

    @Override
    public Optional<Product> findByBarcode(String barcode) {
        if (barcode == null || barcode.isBlank()) {
            return Optional.empty();
        }
        String sql = SELECT_COLUMNS + " WHERE LOWER(barcode) = LOWER(?) LIMIT 1";
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, barcode.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to load product by barcode: " + barcode, e);
        }
    }

    @Override
    public Optional<Product> findByBarcodeOrBatchNo(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        String trimmed = code.trim();
        String sql = SELECT_COLUMNS
                + " WHERE LOWER(barcode) = LOWER(?) OR LOWER(batch_no) = LOWER(?) LIMIT 1";
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, trimmed);
            ps.setString(2, trimmed);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to load product by code: " + code, e);
        }
    }

    @Override
    public List<Product> searchByNameOrCode(String query) {
        String trimmed = query == null ? "" : query.trim().toLowerCase();
        if (trimmed.isEmpty()) {
            return findAll();
        }
        String prefix = trimmed + "%";
        String contains = "%" + trimmed + "%";
        String sql = SELECT_COLUMNS + """
                WHERE LOWER(name) LIKE ? OR LOWER(batch_no) LIKE ? OR LOWER(barcode) LIKE ?
                ORDER BY
                  CASE WHEN LOWER(name) LIKE ? OR LOWER(batch_no) LIKE ? THEN 0 ELSE 1 END,
                  name ASC, batch_no ASC
                """;
        List<Product> products = new ArrayList<>();
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, contains);
            ps.setString(2, contains);
            ps.setString(3, contains);
            ps.setString(4, prefix);
            ps.setString(5, prefix);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    products.add(mapRow(rs));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to search products for query: " + query, e);
        }
        return products;
    }

    @Override
    public int getAvailableStock(String productId) {
        return findById(productId).isPresent() ? Integer.MAX_VALUE : 0;
    }

    @Override
    public List<Product> findAll() {
        String sql = SELECT_COLUMNS + " ORDER BY name ASC, batch_no ASC";
        List<Product> products = new ArrayList<>();
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                products.add(mapRow(rs));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to list products", e);
        }
        return products;
    }

    @Override
    public void saveProduct(Product product) {
        Objects.requireNonNull(product, "Product is required");
        String sql = """
                INSERT INTO products (
                    product_id, barcode, batch_no, name, category, unit_label,
                    unit_price, is_restricted, scheme_id, sync_status, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', datetime('now'))
                ON CONFLICT(product_id) DO UPDATE SET
                    barcode = excluded.barcode,
                    batch_no = excluded.batch_no,
                    name = excluded.name,
                    category = excluded.category,
                    unit_label = excluded.unit_label,
                    unit_price = excluded.unit_price,
                    is_restricted = excluded.is_restricted,
                    scheme_id = excluded.scheme_id,
                    sync_status = 'PENDING',
                    updated_at = datetime('now')
                """;
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, product.productId());
            ps.setString(2, product.barcode());
            ps.setString(3, product.batchNo());
            ps.setString(4, product.name());
            ps.setString(5, product.category() != null ? product.category() : "Fertilizers");
            ps.setString(6, product.unitLabel() != null ? product.unitLabel() : "unit");
            ps.setBigDecimal(7, product.unitPrice().setScale(2, RoundingMode.HALF_UP));
            ps.setInt(8, product.restricted() ? 1 : 0);
            ps.setString(9, product.schemeId());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to save product: " + product.productId(), e);
        }
    }

    private Product mapRow(ResultSet rs) throws SQLException {
        String priceStr = rs.getString("unit_price");
        BigDecimal unitPrice = priceStr != null
                ? new BigDecimal(priceStr).setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        String category = rs.getString("category");
        String unitLabel = rs.getString("unit_label");
        return new Product(
                rs.getString("product_id"),
                rs.getString("barcode"),
                rs.getString("batch_no"),
                rs.getString("name"),
                category != null ? category : "Fertilizers",
                unitLabel != null ? unitLabel : "unit",
                unitPrice,
                rs.getInt("is_restricted") == 1,
                rs.getString("scheme_id")
        );
    }
}
