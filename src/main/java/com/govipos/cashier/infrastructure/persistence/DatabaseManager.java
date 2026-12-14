package com.govipos.cashier.infrastructure.persistence;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Offline-first SQLite / SQLCipher connection manager and schema migration runner.
 * Shared across Branch Manager and Cashier local modules.
 */
public final class DatabaseManager {

    private static final String DEFAULT_DB_URL = "jdbc:sqlite:govipos_cashier.db";
    private static final String SCHEMA_RESOURCE = "/db/schema.sql";

    private final String dbUrl;
    private final String cipherKey;

    public DatabaseManager() {
        this(DEFAULT_DB_URL, System.getenv("GOVIPOS_DB_KEY"));
    }

    public DatabaseManager(String dbUrl, String cipherKey) {
        this.dbUrl = dbUrl;
        this.cipherKey = cipherKey;
    }

    public Connection getConnection() throws SQLException {
        Connection conn = DriverManager.getConnection(dbUrl);
        try (Statement stmt = conn.createStatement()) {
            if (cipherKey != null && !cipherKey.isBlank()) {
                stmt.execute("PRAGMA key = '" + cipherKey.replace("'", "''") + "';");
            }
            stmt.execute("PRAGMA foreign_keys = ON;");
        }
        return conn;
    }

    public void runMigrations() throws Exception {
        InputStream in = getClass().getResourceAsStream(SCHEMA_RESOURCE);
        if (in == null) {
            throw new IllegalStateException("Migration script not found: " + SCHEMA_RESOURCE);
        }
        String sql;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            sql = reader.lines()
                    .filter(line -> !line.trim().startsWith("--"))
                    .collect(Collectors.joining("\n"));
        }
        try (Connection conn = getConnection(); Statement stmt = conn.createStatement()) {
            for (String statement : sql.split(";")) {
                String trimmed = statement.trim();
                if (!trimmed.isEmpty()) {
                    stmt.execute(trimmed);
                }
            }
            ensureCustomerColumns(conn);
            ensureSchemeColumns(conn);
            ensureProductColumns(conn);
        }
    }

    private void ensureCustomerColumns(Connection conn) throws SQLException {
        Set<String> cols = getExistingColumns(conn, "customers");
        try (Statement stmt = conn.createStatement()) {
            if (!cols.contains("reg_no")) {
                stmt.execute("ALTER TABLE customers ADD COLUMN reg_no TEXT DEFAULT ''");
            }
            if (!cols.contains("repaid_amount")) {
                stmt.execute("ALTER TABLE customers ADD COLUMN repaid_amount NUMERIC(12, 2) NOT NULL DEFAULT 0.00");
            }
            if (!cols.contains("is_deleted")) {
                stmt.execute("ALTER TABLE customers ADD COLUMN is_deleted INTEGER NOT NULL DEFAULT 0");
            }
            if (!cols.contains("branch_id")) {
                stmt.execute("ALTER TABLE customers ADD COLUMN branch_id TEXT NOT NULL DEFAULT 'BR-PIL-01'");
            }
            if (!cols.contains("sync_status")) {
                stmt.execute("ALTER TABLE customers ADD COLUMN sync_status TEXT NOT NULL DEFAULT 'PENDING'");
            }
            if (!cols.contains("created_at")) {
                stmt.execute("ALTER TABLE customers ADD COLUMN created_at TEXT NOT NULL DEFAULT ''");
            }
            if (!cols.contains("updated_at")) {
                stmt.execute("ALTER TABLE customers ADD COLUMN updated_at TEXT NOT NULL DEFAULT ''");
            }
        }
    }

    private void ensureSchemeColumns(Connection conn) throws SQLException {
        Set<String> cols = getExistingColumns(conn, "schemes");
        try (Statement stmt = conn.createStatement()) {
            if (!cols.contains("scheme_type")) {
                stmt.execute("ALTER TABLE schemes ADD COLUMN scheme_type TEXT NOT NULL DEFAULT 'CONTROLLED_PRICE'");
            }
            if (!cols.contains("scheme_value")) {
                stmt.execute("ALTER TABLE schemes ADD COLUMN scheme_value NUMERIC(12, 2) NOT NULL DEFAULT 0.00");
            }
            if (!cols.contains("applicable_to")) {
                stmt.execute("ALTER TABLE schemes ADD COLUMN applicable_to TEXT NOT NULL DEFAULT 'Fertilizers'");
            }
            if (!cols.contains("is_deleted")) {
                stmt.execute("ALTER TABLE schemes ADD COLUMN is_deleted INTEGER NOT NULL DEFAULT 0");
            }
            if (!cols.contains("branch_id")) {
                stmt.execute("ALTER TABLE schemes ADD COLUMN branch_id TEXT NOT NULL DEFAULT 'BR-PIL-01'");
            }
            if (!cols.contains("sync_status")) {
                stmt.execute("ALTER TABLE schemes ADD COLUMN sync_status TEXT NOT NULL DEFAULT 'PENDING'");
            }
            if (!cols.contains("created_at")) {
                stmt.execute("ALTER TABLE schemes ADD COLUMN created_at TEXT NOT NULL DEFAULT ''");
            }
            if (!cols.contains("updated_at")) {
                stmt.execute("ALTER TABLE schemes ADD COLUMN updated_at TEXT NOT NULL DEFAULT ''");
            }
        }
    }

    private void ensureProductColumns(Connection conn) throws SQLException {
        Set<String> cols = getExistingColumns(conn, "products");
        try (Statement stmt = conn.createStatement()) {
            if (!cols.contains("category")) {
                stmt.execute("ALTER TABLE products ADD COLUMN category TEXT NOT NULL DEFAULT 'Fertilizers'");
            }
            if (!cols.contains("branch_id")) {
                stmt.execute("ALTER TABLE products ADD COLUMN branch_id TEXT NOT NULL DEFAULT 'BR-PIL-01'");
            }
            if (!cols.contains("sync_status")) {
                stmt.execute("ALTER TABLE products ADD COLUMN sync_status TEXT NOT NULL DEFAULT 'PENDING'");
            }
            if (!cols.contains("updated_at")) {
                stmt.execute("ALTER TABLE products ADD COLUMN updated_at TEXT NOT NULL DEFAULT ''");
            }
        }
    }

    private Set<String> getExistingColumns(Connection conn, String tableName) throws SQLException {
        Set<String> existingCols = new HashSet<>();
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("PRAGMA table_info(" + tableName + ")")) {
            while (rs.next()) {
                existingCols.add(rs.getString("name").toLowerCase());
            }
        }
        return existingCols;
    }
}
