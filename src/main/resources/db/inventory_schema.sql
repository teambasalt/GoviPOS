-- GoviPOS Inventory Operations Local SQLite Schema
PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS inventory_items (
    product_id        TEXT PRIMARY KEY,
    sku               TEXT NOT NULL UNIQUE,
    item_name         TEXT NOT NULL,
    category          TEXT NOT NULL,
    unit_label        TEXT NOT NULL DEFAULT 'Units',
    max_quantity      INTEGER NOT NULL DEFAULT 500 CHECK (max_quantity >= 0),
    min_quantity      INTEGER NOT NULL DEFAULT 20 CHECK (min_quantity >= 0),
    current_grn_qty   INTEGER NOT NULL DEFAULT 0 CHECK (current_grn_qty >= 0),
    unit_cost         NUMERIC(12, 2) NOT NULL CHECK (unit_cost >= 0.00),
    unit_sale_price   NUMERIC(12, 2) NOT NULL CHECK (unit_sale_price >= 0.00),
    branch_code       TEXT NOT NULL DEFAULT 'Piliyandala #01',
    sync_status       TEXT NOT NULL DEFAULT 'PENDING' CHECK (sync_status IN ('PENDING', 'SYNCED', 'FAILED')),
    created_at        TEXT NOT NULL DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS inventory_batches (
    batch_no          TEXT PRIMARY KEY,
    product_id        TEXT NOT NULL,
    product_name      TEXT NOT NULL,
    quantity          INTEGER NOT NULL DEFAULT 0,
    reorder_threshold INTEGER NOT NULL DEFAULT 10,
    expiry_date       TEXT,
    status            TEXT NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'EXPIRED', 'DISPOSED'))
);

CREATE TABLE IF NOT EXISTS warehouse_stats (
    branch_code      TEXT PRIMARY KEY,
    active_batches   INTEGER NOT NULL DEFAULT 1420,
    low_count_alerts INTEGER NOT NULL DEFAULT 3,
    expired_batches  INTEGER NOT NULL DEFAULT 2
);

INSERT OR IGNORE INTO warehouse_stats (branch_code, active_batches, low_count_alerts, expired_batches)
VALUES ('Piliyandala #01', 1420, 3, 2);
