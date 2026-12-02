-- GoviPOS Cloud Product & Inventory PostgreSQL Schema (All monetary amounts in LKR)
-- Target DBMS: PostgreSQL 15+ (Supabase / Cloud PostgreSQL / FastAPI Backend)

CREATE TABLE IF NOT EXISTS products (
    product_id        VARCHAR(64) PRIMARY KEY,
    sku               VARCHAR(64) NOT NULL UNIQUE,
    item_name         VARCHAR(255) NOT NULL,
    category          VARCHAR(128) NOT NULL CHECK (category IN (
                          'Fertilizer & Soil Nutrients',
                          'Crop Protection / Agrochemicals',
                          'Certified Seeds & Grains',
                          'Organic Amendments'
                      )),
    unit_label        VARCHAR(32) NOT NULL DEFAULT 'Units',
    max_quantity      INTEGER NOT NULL DEFAULT 500 CHECK (max_quantity >= 0),
    min_quantity      INTEGER NOT NULL DEFAULT 20 CHECK (min_quantity >= 0),
    current_grn_qty   INTEGER NOT NULL DEFAULT 0 CHECK (current_grn_qty >= 0),
    unit_cost         NUMERIC(12, 2) NOT NULL CHECK (unit_cost >= 0.00),
    unit_sale_price   NUMERIC(12, 2) NOT NULL CHECK (unit_sale_price >= 0.00),
    branch_code       VARCHAR(64) NOT NULL DEFAULT 'Piliyandala #01',
    created_by        VARCHAR(128),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_qty_thresholds CHECK (max_quantity >= min_quantity)
);

CREATE TABLE IF NOT EXISTS inventory_batches (
    batch_no          VARCHAR(64) PRIMARY KEY,
    product_id        VARCHAR(64) NOT NULL REFERENCES products(product_id) ON DELETE CASCADE,
    product_name      VARCHAR(255) NOT NULL,
    quantity          INTEGER NOT NULL DEFAULT 0 CHECK (quantity >= 0),
    reorder_threshold INTEGER NOT NULL DEFAULT 10 CHECK (reorder_threshold >= 0),
    expiry_date       DATE,
    status            VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'EXPIRED', 'DISPOSED')),
    branch_code       VARCHAR(64) NOT NULL DEFAULT 'Piliyandala #01',
    created_at        TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS warehouse_stats (
    branch_code       VARCHAR(64) PRIMARY KEY,
    active_batches    INTEGER NOT NULL DEFAULT 1420,
    low_count_alerts  INTEGER NOT NULL DEFAULT 3,
    expired_batches   INTEGER NOT NULL DEFAULT 2,
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_products_category ON products(category);
CREATE INDEX IF NOT EXISTS idx_products_item_name ON products(item_name);
CREATE INDEX IF NOT EXISTS idx_products_branch_code ON products(branch_code);
CREATE INDEX IF NOT EXISTS idx_inventory_batches_product_id ON inventory_batches(product_id);

INSERT INTO warehouse_stats (branch_code, active_batches, low_count_alerts, expired_batches)
VALUES ('Piliyandala #01', 1420, 3, 2)
ON CONFLICT (branch_code) DO NOTHING;
