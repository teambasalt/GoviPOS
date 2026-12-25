package com.govipos.common.schemes;

import com.govipos.cashier.domain.model.Scheme;
import com.govipos.cashier.domain.model.Scheme.SchemeType;
import com.govipos.cashier.infrastructure.persistence.DatabaseManager;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Shared SQLite DAO for Branch Manager scheme CRUD/search/soft-delete and Cashier active scheme loading.
 */
public class SchemeDao {

    private final DatabaseManager dbManager;

    public SchemeDao(DatabaseManager dbManager) {
        this.dbManager = dbManager;
    }

    public List<Scheme> findAllActive() throws SQLException {
        String sql = """
                SELECT scheme_id, name, scheme_type, scheme_value, applicable_to,
                       condition_desc, authority, valid_until, controlled_price,
                       discount_amount, is_active, is_deleted
                FROM schemes
                WHERE is_active = 1 AND is_deleted = 0
                ORDER BY rowid DESC
                """;
        List<Scheme> list = new ArrayList<>();
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapRow(rs));
            }
        }
        return list;
    }

    public List<Scheme> searchActiveSchemes(String query) throws SQLException {
        String trimmed = query == null ? "" : query.trim().toLowerCase();
        if (trimmed.isEmpty()) {
            return findAllActive();
        }
        String like = "%" + trimmed + "%";
        String sql = """
                SELECT scheme_id, name, scheme_type, scheme_value, applicable_to,
                       condition_desc, authority, valid_until, controlled_price,
                       discount_amount, is_active, is_deleted
                FROM schemes
                WHERE is_active = 1 AND is_deleted = 0
                  AND (LOWER(name) LIKE ? OR LOWER(applicable_to) LIKE ? OR LOWER(scheme_type) LIKE ?)
                ORDER BY rowid DESC
                """;
        List<Scheme> list = new ArrayList<>();
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, like);
            ps.setString(2, like);
            ps.setString(3, like);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
        }
        return list;
    }

    public int countActiveSchemes() throws SQLException {
        String sql = "SELECT COUNT(*) FROM schemes WHERE is_active = 1 AND is_deleted = 0";
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    /**
     * Reads distinct non-empty category values directly from the local SQLite products.category column.
     */
    public List<String> findDistinctProductCategories() throws SQLException {
        String sql = """
                SELECT DISTINCT TRIM(category) AS category_name
                FROM products
                WHERE category IS NOT NULL AND TRIM(category) <> ''
                ORDER BY LOWER(TRIM(category)) ASC
                """;
        List<String> categories = new ArrayList<>();
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String category = rs.getString("category_name");
                if (category != null && !category.isBlank()) {
                    categories.add(category.trim());
                }
            }
        }
        return categories;
    }

    public Optional<Scheme> findById(String schemeId) throws SQLException {
        String sql = """
                SELECT scheme_id, name, scheme_type, scheme_value, applicable_to,
                       condition_desc, authority, valid_until, controlled_price,
                       discount_amount, is_active, is_deleted
                FROM schemes
                WHERE scheme_id = ? AND is_deleted = 0
                """;
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, schemeId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    public Optional<Scheme> findByIdIncludingDeleted(String schemeId) throws SQLException {
        String sql = """
                SELECT scheme_id, name, scheme_type, scheme_value, applicable_to,
                       condition_desc, authority, valid_until, controlled_price,
                       discount_amount, is_active, is_deleted
                FROM schemes
                WHERE scheme_id = ?
                """;
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, schemeId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    public void saveScheme(Scheme scheme) throws SQLException {
        String sql = """
                INSERT INTO schemes (
                    scheme_id, name, scheme_type, scheme_value, applicable_to,
                    condition_desc, authority, valid_until, controlled_price,
                    discount_amount, is_active, is_deleted, sync_status, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', datetime('now'))
                ON CONFLICT(scheme_id) DO UPDATE SET
                    name = excluded.name,
                    scheme_type = excluded.scheme_type,
                    scheme_value = excluded.scheme_value,
                    applicable_to = excluded.applicable_to,
                    condition_desc = excluded.condition_desc,
                    authority = excluded.authority,
                    valid_until = excluded.valid_until,
                    controlled_price = excluded.controlled_price,
                    discount_amount = excluded.discount_amount,
                    is_active = excluded.is_active,
                    is_deleted = excluded.is_deleted,
                    sync_status = 'PENDING',
                    updated_at = datetime('now')
                """;
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, scheme.schemeId());
            ps.setString(2, scheme.name());
            ps.setString(3, scheme.schemeType().name());
            ps.setBigDecimal(4, scheme.schemeValue());
            ps.setString(5, scheme.applicableTo());
            ps.setString(6, scheme.conditionDesc() != null ? scheme.conditionDesc() : "");
            ps.setString(7, scheme.authority() != null ? scheme.authority() : "Ministry of Agriculture / Branch");
            ps.setString(8, scheme.validUntil());
            ps.setBigDecimal(9, scheme.controlledPrice());
            ps.setBigDecimal(10, scheme.discountAmount() != null ? scheme.discountAmount() : BigDecimal.ZERO);
            ps.setInt(11, scheme.active() ? 1 : 0);
            ps.setInt(12, scheme.deleted() ? 1 : 0);
            ps.executeUpdate();
        }
    }

    public boolean softDeleteScheme(String schemeId) throws SQLException {
        String sql = """
                UPDATE schemes
                SET is_deleted = 1, is_active = 0, sync_status = 'PENDING', updated_at = datetime('now')
                WHERE scheme_id = ? AND is_deleted = 0
                """;
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, schemeId);
            return ps.executeUpdate() > 0;
        }
    }

    private Scheme mapRow(ResultSet rs) throws SQLException {
        String typeStr = rs.getString("scheme_type");
        SchemeType type = typeStr != null ? SchemeType.fromDisplayName(typeStr) : SchemeType.CONTROLLED_PRICE;
        String valStr = rs.getString("scheme_value");
        BigDecimal value = valStr != null ? new BigDecimal(valStr) : BigDecimal.ZERO;
        String cpStr = rs.getString("controlled_price");
        BigDecimal controlledPrice = cpStr != null ? new BigDecimal(cpStr) : null;
        String discStr = rs.getString("discount_amount");
        BigDecimal discountAmount = discStr != null ? new BigDecimal(discStr) : BigDecimal.ZERO;

        return new Scheme(
                rs.getString("scheme_id"),
                rs.getString("name"),
                type,
                value,
                rs.getString("applicable_to"),
                rs.getString("condition_desc"),
                rs.getString("authority"),
                rs.getString("valid_until"),
                controlledPrice,
                discountAmount,
                rs.getInt("is_active") == 1,
                rs.getInt("is_deleted") == 1
        );
    }
}
