-- GoviPOS Central PostgreSQL Product & Category Schema
-- Central catalog shared across all branches (no branch_id or stock quantity).
-- Note: Alembic migration 0002_create_categories_and_products_tables.py creates
-- these same tables when running `alembic upgrade head`.

CREATE TABLE IF NOT EXISTS categories (
    id   SERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS ix_categories_name_lower
    ON categories (LOWER(name));

INSERT INTO categories (name) VALUES
    ('Fertilizer'),
    ('Seed'),
    ('Pesticide'),
    ('Agrochemical')
ON CONFLICT DO NOTHING;

CREATE TABLE IF NOT EXISTS products (
    id           SERIAL PRIMARY KEY,
    name         VARCHAR(150) NOT NULL,
    category_id  INTEGER NOT NULL REFERENCES categories(id) ON DELETE RESTRICT,
    unit         VARCHAR(20) NOT NULL CHECK (unit IN ('kg', 'litre', 'packet')),
    min_quantity NUMERIC(12, 2) NOT NULL CHECK (min_quantity >= 0),
    max_quantity NUMERIC(12, 2) NOT NULL CHECK (max_quantity > min_quantity),
    cost_price   NUMERIC(12, 2) NOT NULL CHECK (cost_price > 0),
    sale_price   NUMERIC(12, 2) NOT NULL CHECK (sale_price > 0),
    status       VARCHAR(20) NOT NULL DEFAULT 'active',
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS ix_products_name_lower
    ON products (LOWER(name));
