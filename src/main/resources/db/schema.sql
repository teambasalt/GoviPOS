-- GoviPOS Local SQLite/SQLCipher Schema (All monetary amounts in LKR)
PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS customers (
    customer_id   TEXT PRIMARY KEY,
    name          TEXT NOT NULL,
    phone         TEXT NOT NULL,
    reg_no        TEXT DEFAULT '',
    credit_tier   TEXT NOT NULL DEFAULT 'BRONZE' CHECK (credit_tier IN ('BRONZE', 'SILVER', 'GOLD', 'PLATINUM', 'DIAMOND')),
    credit_limit  NUMERIC(12, 2) NOT NULL DEFAULT 5000.00,
    credit_used   NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    repaid_amount NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    credit_status TEXT NOT NULL DEFAULT 'PAYMENT_COMPLETE' CHECK (credit_status IN ('PAYMENT_DUE', 'PAYMENT_COMPLETE', 'DEFAULT')),
    is_deleted    INTEGER NOT NULL DEFAULT 0 CHECK (is_deleted IN (0, 1)),
    branch_id     TEXT NOT NULL DEFAULT 'BR-PIL-01',
    sync_status   TEXT NOT NULL DEFAULT 'PENDING' CHECK (sync_status IN ('PENDING', 'SYNCED', 'FAILED')),
    created_at    TEXT NOT NULL DEFAULT (datetime('now')),
    updated_at    TEXT NOT NULL DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS schemes (
    scheme_id        TEXT PRIMARY KEY,
    name             TEXT NOT NULL,
    scheme_type      TEXT NOT NULL DEFAULT 'CONTROLLED_PRICE' CHECK (scheme_type IN ('CONTROLLED_PRICE', 'CONTROLLED_QUANTITY')),
    scheme_value     NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    applicable_to    TEXT NOT NULL DEFAULT 'Fertilizers',
    condition_desc   TEXT NOT NULL DEFAULT '',
    authority        TEXT NOT NULL DEFAULT 'Ministry of Agriculture / Branch',
    valid_until      TEXT NOT NULL,
    controlled_price NUMERIC(12, 2),
    discount_amount  NUMERIC(12, 2) DEFAULT 0.00,
    is_active        INTEGER NOT NULL DEFAULT 1 CHECK (is_active IN (0, 1)),
    is_deleted       INTEGER NOT NULL DEFAULT 0 CHECK (is_deleted IN (0, 1)),
    branch_id        TEXT NOT NULL DEFAULT 'BR-PIL-01',
    sync_status      TEXT NOT NULL DEFAULT 'PENDING' CHECK (sync_status IN ('PENDING', 'SYNCED', 'FAILED')),
    created_at       TEXT NOT NULL DEFAULT (datetime('now')),
    updated_at       TEXT NOT NULL DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS scheme_products (
    scheme_id    TEXT NOT NULL REFERENCES schemes(scheme_id) ON DELETE CASCADE,
    product_id   TEXT NOT NULL,
    product_name TEXT NOT NULL DEFAULT '',
    barcode      TEXT NOT NULL DEFAULT '',
    PRIMARY KEY (scheme_id, product_id)
);

CREATE TABLE IF NOT EXISTS products (
    product_id    TEXT PRIMARY KEY,
    barcode       TEXT NOT NULL,
    batch_no      TEXT NOT NULL,
    name          TEXT NOT NULL,
    category      TEXT NOT NULL DEFAULT 'Fertilizers',
    unit_label    TEXT NOT NULL DEFAULT 'unit',
    unit_price    NUMERIC(12, 2) NOT NULL,
    is_restricted INTEGER NOT NULL DEFAULT 0 CHECK (is_restricted IN (0, 1)),
    scheme_id     TEXT REFERENCES schemes(scheme_id),
    branch_id     TEXT NOT NULL DEFAULT 'BR-PIL-01',
    sync_status   TEXT NOT NULL DEFAULT 'PENDING' CHECK (sync_status IN ('PENDING', 'SYNCED', 'FAILED')),
    updated_at    TEXT NOT NULL DEFAULT (datetime('now')),
    UNIQUE (barcode, batch_no)
);

CREATE TABLE IF NOT EXISTS sales (
    sale_id         TEXT PRIMARY KEY,
    customer_id     TEXT REFERENCES customers(customer_id),
    tx_mode         TEXT NOT NULL CHECK (tx_mode IN ('CASH', 'CREDIT')),
    payment_method  TEXT NOT NULL CHECK (payment_method IN ('CASH', 'CARD', 'QR')),
    cash_amount     NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    credit_amount   NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    scheme_discount NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    grand_total     NUMERIC(12, 2) NOT NULL,
    branch_id       TEXT NOT NULL DEFAULT 'BR-PIL-01',
    sync_status     TEXT NOT NULL DEFAULT 'PENDING' CHECK (sync_status IN ('PENDING', 'SYNCED', 'FAILED')),
    created_at      TEXT NOT NULL DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS sale_items (
    sale_item_id TEXT PRIMARY KEY,
    sale_id      TEXT NOT NULL REFERENCES sales(sale_id) ON DELETE CASCADE,
    product_id   TEXT NOT NULL REFERENCES products(product_id),
    batch_no     TEXT NOT NULL,
    quantity     INTEGER NOT NULL CHECK (quantity > 0),
    unit_price   NUMERIC(12, 2) NOT NULL,
    scheme_id    TEXT REFERENCES schemes(scheme_id),
    total_price  NUMERIC(12, 2) NOT NULL,
    approved_by  TEXT
);

CREATE TABLE IF NOT EXISTS refund_requests (
    refund_id     TEXT PRIMARY KEY,
    customer_name TEXT NOT NULL,
    batch_no      TEXT NOT NULL,
    quantity      INTEGER NOT NULL CHECK (quantity > 0),
    reason        TEXT NOT NULL,
    refund_value  NUMERIC(12, 2) NOT NULL,
    status        TEXT NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    branch_id     TEXT NOT NULL DEFAULT 'BR-PIL-01',
    sync_status   TEXT NOT NULL DEFAULT 'PENDING' CHECK (sync_status IN ('PENDING', 'SYNCED', 'FAILED')),
    created_at    TEXT NOT NULL DEFAULT (datetime('now'))
);
