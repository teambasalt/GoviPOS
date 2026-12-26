-- GoviPOS PostgreSQL GRN, Batches & Stock Movement Schema
-- Note: Alembic migration 0003_create_grn_tables.py creates these tables automatically.
-- TODO: Add FOREIGN KEY (branch_id) REFERENCES branches(id) once branches table is created.
-- TODO: Add FOREIGN KEY (created_by) REFERENCES users(id) once users table is created.

CREATE TABLE IF NOT EXISTS grn (
    id            SERIAL PRIMARY KEY,
    grn_no        VARCHAR(32) UNIQUE,
    branch_id     INTEGER NOT NULL,
    supplier_id   INTEGER NOT NULL REFERENCES suppliers(id) ON DELETE RESTRICT,
    invoice_no    VARCHAR(100) NOT NULL,
    received_date DATE NOT NULL,
    created_by    INTEGER,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_grn_supplier_invoice UNIQUE (supplier_id, invoice_no)
);

CREATE TABLE IF NOT EXISTS batches (
    id            SERIAL PRIMARY KEY,
    grn_id        INTEGER NOT NULL REFERENCES grn(id) ON DELETE CASCADE,
    branch_id     INTEGER NOT NULL,
    product_id    INTEGER NOT NULL REFERENCES products(id) ON DELETE RESTRICT,
    batch_no      VARCHAR(100) NOT NULL,
    mfg_date      DATE,
    expiry_date   DATE,
    qty_received  NUMERIC(12, 2) NOT NULL CHECK (qty_received > 0),
    qty_remaining NUMERIC(12, 2) NOT NULL CHECK (qty_remaining >= 0),
    cost_price    NUMERIC(12, 2) NOT NULL CHECK (cost_price > 0),
    sale_price    NUMERIC(12, 2) NOT NULL CHECK (sale_price > 0)
);

CREATE TABLE IF NOT EXISTS stock_movement (
    id         SERIAL PRIMARY KEY,
    batch_id   INTEGER NOT NULL REFERENCES batches(id) ON DELETE CASCADE,
    branch_id  INTEGER NOT NULL,
    type       VARCHAR(20) NOT NULL CHECK (type IN ('GRN', 'SALE', 'DISPOSAL')),
    quantity   NUMERIC(12, 2) NOT NULL,
    created_by INTEGER,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
