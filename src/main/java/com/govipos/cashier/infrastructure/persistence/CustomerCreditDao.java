package com.govipos.cashier.infrastructure.persistence;

import com.govipos.cashier.domain.model.Customer;
import com.govipos.cashier.domain.model.Customer.CreditStatus;
import com.govipos.cashier.domain.model.Customer.CreditTier;
import com.govipos.cashier.domain.port.CustomerCreditRepository;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * SQLite DAO for customer credit profile CRUD, dynamic search, soft-delete, and tier persistence.
 */
public class CustomerCreditDao implements CustomerCreditRepository {

    private final DatabaseManager dbManager;

    public CustomerCreditDao(DatabaseManager dbManager) {
        this.dbManager = dbManager;
    }

    @Override
    public Optional<Customer> findById(String customerId) {
        String sql = """
                SELECT customer_id, name, phone, reg_no, credit_tier, credit_limit,
                       credit_used, repaid_amount, credit_status, is_deleted
                FROM customers
                WHERE customer_id = ? AND is_deleted = 0
                """;
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, customerId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to load customer by ID: " + customerId, e);
        }
    }

    @Override
    public Optional<Customer> findByIdIncludingDeleted(String customerId) {
        String sql = """
                SELECT customer_id, name, phone, reg_no, credit_tier, credit_limit,
                       credit_used, repaid_amount, credit_status, is_deleted
                FROM customers
                WHERE customer_id = ?
                """;
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, customerId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to load customer including deleted: " + customerId, e);
        }
    }

    /**
     * Searches active (non-deleted) customers by name or phone number.
     * Orders prefix matches first, then most recently registered customers first.
     */
    @Override
    public List<Customer> searchActiveCustomers(String query) {
        String trimmed = query == null ? "" : query.trim().toLowerCase();
        List<Customer> results = new ArrayList<>();

        if (trimmed.isEmpty()) {
            String sql = """
                    SELECT customer_id, name, phone, reg_no, credit_tier, credit_limit,
                           credit_used, repaid_amount, credit_status, is_deleted
                    FROM customers
                    WHERE is_deleted = 0
                    ORDER BY rowid DESC
                    """;
            try (Connection conn = dbManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapRow(rs));
                }
            } catch (SQLException e) {
                throw new IllegalStateException("Failed to list active customers", e);
            }
            return results;
        }

        String prefixPattern = trimmed + "%";
        String containsPattern = "%" + trimmed + "%";
        String sql = """
                SELECT customer_id, name, phone, reg_no, credit_tier, credit_limit,
                       credit_used, repaid_amount, credit_status, is_deleted
                FROM customers
                WHERE is_deleted = 0
                  AND (LOWER(name) LIKE ? OR LOWER(phone) LIKE ?)
                ORDER BY
                  CASE WHEN LOWER(name) LIKE ? OR LOWER(phone) LIKE ? THEN 0 ELSE 1 END,
                  rowid DESC
                """;
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, containsPattern);
            ps.setString(2, containsPattern);
            ps.setString(3, prefixPattern);
            ps.setString(4, prefixPattern);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapRow(rs));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to search active customers", e);
        }
        return results;
    }

    @Override
    public void saveCustomer(Customer customer) {
        String sql = """
                INSERT INTO customers (
                    customer_id, name, phone, reg_no, credit_tier, credit_limit,
                    credit_used, repaid_amount, credit_status, is_deleted
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(customer_id) DO UPDATE SET
                    name = excluded.name,
                    phone = excluded.phone,
                    reg_no = excluded.reg_no,
                    credit_tier = excluded.credit_tier,
                    credit_limit = excluded.credit_limit,
                    credit_used = excluded.credit_used,
                    repaid_amount = excluded.repaid_amount,
                    credit_status = excluded.credit_status,
                    is_deleted = excluded.is_deleted
                """;
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, customer.customerId());
            ps.setString(2, customer.name());
            ps.setString(3, customer.phone());
            ps.setString(4, customer.regNo() != null ? customer.regNo() : "");
            ps.setString(5, customer.creditTier().name());
            ps.setBigDecimal(6, customer.creditLimit());
            ps.setBigDecimal(7, customer.creditUsed());
            ps.setBigDecimal(8, customer.repaidAmount() != null ? customer.repaidAmount() : BigDecimal.ZERO);
            ps.setString(9, customer.creditStatus().name());
            ps.setInt(10, customer.deleted() ? 1 : 0);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to save customer: " + customer.customerId(), e);
        }
    }

    /**
     * Soft-deletes a customer record so historical records remain recoverable in SQLite.
     */
    @Override
    public boolean softDeleteCustomer(String customerId) {
        String sql = "UPDATE customers SET is_deleted = 1 WHERE customer_id = ? AND is_deleted = 0";
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, customerId);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to soft-delete customer: " + customerId, e);
        }
    }

    private Customer mapRow(ResultSet rs) throws SQLException {
        String regNo = rs.getString("reg_no");
        String repaidStr = rs.getString("repaid_amount");
        return new Customer(
                rs.getString("customer_id"),
                rs.getString("name"),
                rs.getString("phone"),
                regNo != null ? regNo : "",
                CreditTier.valueOf(rs.getString("credit_tier")),
                new BigDecimal(rs.getString("credit_limit")),
                new BigDecimal(rs.getString("credit_used")),
                repaidStr != null ? new BigDecimal(repaidStr) : BigDecimal.ZERO,
                CreditStatus.valueOf(rs.getString("credit_status")),
                rs.getInt("is_deleted") == 1
        );
    }
}
