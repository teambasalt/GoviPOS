package com.govipos.inventory.dashboard;

import com.govipos.inventory.db.InventoryDatabaseManager;
import com.govipos.inventory.model.InventoryBatch;
import com.govipos.inventory.model.InventoryItem;
import com.govipos.inventory.model.WarehouseSummary;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * SQLite DAO for loading and persisting warehouse inventory batch summaries and product items.
 */
public class InventoryBatchDao {

    private final InventoryDatabaseManager dbManager;

    public InventoryBatchDao(InventoryDatabaseManager dbManager) {
        this.dbManager = dbManager;
    }

    public Optional<WarehouseSummary> findSummaryByBranch(String branchCode) throws SQLException {
        String sql = """
                SELECT active_batches, low_count_alerts, expired_batches
                FROM warehouse_stats
                WHERE branch_code = ?
                """;
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, branchCode);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int active = rs.getInt("active_batches");
                    int low = rs.getInt("low_count_alerts");
                    int expired = rs.getInt("expired_batches");
                    return Optional.of(new WarehouseSummary(active, low, expired, low > 0));
                }
                return Optional.empty();
            }
        }
    }

    public void saveSummary(String branchCode, WarehouseSummary summary) throws SQLException {
        String sql = """
                INSERT INTO warehouse_stats (branch_code, active_batches, low_count_alerts, expired_batches)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(branch_code) DO UPDATE SET
                    active_batches = excluded.active_batches,
                    low_count_alerts = excluded.low_count_alerts,
                    expired_batches = excluded.expired_batches
                """;
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, branchCode);
            ps.setInt(2, summary.activeBatches());
            ps.setInt(3, summary.lowCountAlerts());
            ps.setInt(4, summary.expiredBatches());
            ps.executeUpdate();
        }
    }

    public void saveBatch(InventoryBatch batch) throws SQLException {
        String sql = """
                INSERT INTO inventory_batches (batch_no, product_id, product_name, quantity, reorder_threshold, expiry_date, status)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(batch_no) DO UPDATE SET
                    product_id = excluded.product_id,
                    product_name = excluded.product_name,
                    quantity = excluded.quantity,
                    reorder_threshold = excluded.reorder_threshold,
                    expiry_date = excluded.expiry_date,
                    status = excluded.status
                """;
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, batch.batchNo());
            ps.setString(2, batch.productId());
            ps.setString(3, batch.productName());
            ps.setInt(4, batch.quantity());
            ps.setInt(5, batch.reorderThreshold());
            ps.setString(6, batch.expiryDate() != null ? batch.expiryDate().toString() : null);
            ps.setString(7, batch.status().name());
            ps.executeUpdate();
        }
    }

    public void saveItem(InventoryItem item) throws SQLException {
        String sql = """
                INSERT INTO inventory_items (
                    product_id, sku, item_name, category, unit_label,
                    max_quantity, min_quantity, current_grn_qty,
                    unit_cost, unit_sale_price, branch_code, sync_status, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(product_id) DO UPDATE SET
                    sku = excluded.sku,
                    item_name = excluded.item_name,
                    category = excluded.category,
                    unit_label = excluded.unit_label,
                    max_quantity = excluded.max_quantity,
                    min_quantity = excluded.min_quantity,
                    current_grn_qty = excluded.current_grn_qty,
                    unit_cost = excluded.unit_cost,
                    unit_sale_price = excluded.unit_sale_price,
                    branch_code = excluded.branch_code,
                    sync_status = excluded.sync_status
                """;
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, item.productId());
            ps.setString(2, item.sku());
            ps.setString(3, item.itemName());
            ps.setString(4, item.category());
            ps.setString(5, item.unitLabel());
            ps.setInt(6, item.maxQuantity());
            ps.setInt(7, item.minQuantity());
            ps.setInt(8, item.currentGrnQuantity());
            ps.setBigDecimal(9, item.unitCost());
            ps.setBigDecimal(10, item.unitSalePrice());
            ps.setString(11, item.branchCode());
            ps.setString(12, item.syncStatus().name());
            ps.setString(13, item.createdAt().toString());
            ps.executeUpdate();
        }
    }

    public void updateItemSyncStatus(String productId, InventoryItem.SyncStatus status) throws SQLException {
        String sql = "UPDATE inventory_items SET sync_status = ? WHERE product_id = ?";
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status.name());
            ps.setString(2, productId);
            ps.executeUpdate();
        }
    }

    public Optional<InventoryItem> findItemById(String productId) throws SQLException {
        String sql = """
                SELECT product_id, sku, item_name, category, unit_label,
                       max_quantity, min_quantity, current_grn_qty,
                       unit_cost, unit_sale_price, branch_code, sync_status, created_at
                FROM inventory_items
                WHERE product_id = ?
                """;
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, productId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapItemRow(rs));
                }
                return Optional.empty();
            }
        }
    }

    public List<InventoryItem> findAllItems() throws SQLException {
        String sql = """
                SELECT product_id, sku, item_name, category, unit_label,
                       max_quantity, min_quantity, current_grn_qty,
                       unit_cost, unit_sale_price, branch_code, sync_status, created_at
                FROM inventory_items
                ORDER BY created_at DESC
                """;
        List<InventoryItem> items = new ArrayList<>();
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                items.add(mapItemRow(rs));
            }
        }
        return items;
    }

    private static InventoryItem mapItemRow(ResultSet rs) throws SQLException {
        String createdRaw = rs.getString("created_at");
        Instant createdAt;
        try {
            createdAt = createdRaw != null ? Instant.parse(createdRaw) : Instant.now();
        } catch (Exception e) {
            createdAt = Instant.now();
        }
        return new InventoryItem(
                rs.getString("product_id"),
                rs.getString("sku"),
                rs.getString("item_name"),
                rs.getString("category"),
                rs.getString("unit_label"),
                rs.getInt("max_quantity"),
                rs.getInt("min_quantity"),
                rs.getInt("current_grn_qty"),
                new BigDecimal(rs.getString("unit_cost")),
                new BigDecimal(rs.getString("unit_sale_price")),
                rs.getString("branch_code"),
                InventoryItem.SyncStatus.valueOf(rs.getString("sync_status")),
                createdAt
        );
    }
}
