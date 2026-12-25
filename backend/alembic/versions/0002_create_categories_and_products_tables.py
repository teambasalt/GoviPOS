"""Create categories and products tables

Revision ID: 0002_create_categories_and_products
Revises: 0001_create_suppliers
Create Date: 2026-12-21
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa

revision: str = "0002_create_products"
down_revision: Union[str, None] = "0001_create_suppliers"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    categories_table = op.create_table(
        "categories",
        sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True, nullable=False),
        sa.Column("name", sa.String(length=100), nullable=False),
    )
    op.create_index(
        "ix_categories_name_lower",
        "categories",
        [sa.text("lower(name)")],
        unique=True,
    )

    op.bulk_insert(
        categories_table,
        [
            {"name": "Fertilizer"},
            {"name": "Seed"},
            {"name": "Pesticide"},
            {"name": "Agrochemical"},
        ],
    )

    op.create_table(
        "products",
        sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True, nullable=False),
        sa.Column("name", sa.String(length=150), nullable=False),
        sa.Column(
            "category_id",
            sa.Integer(),
            sa.ForeignKey("categories.id", ondelete="RESTRICT"),
            nullable=False,
        ),
        sa.Column("unit", sa.String(length=20), nullable=False),
        sa.Column("min_quantity", sa.Numeric(12, 2), nullable=False),
        sa.Column("max_quantity", sa.Numeric(12, 2), nullable=False),
        sa.Column("cost_price", sa.Numeric(12, 2), nullable=False),
        sa.Column("sale_price", sa.Numeric(12, 2), nullable=False),
        sa.Column(
            "status",
            sa.String(length=20),
            nullable=False,
            server_default=sa.text("'active'"),
        ),
        sa.Column(
            "created_at",
            sa.DateTime(timezone=True),
            nullable=False,
            server_default=sa.func.now(),
        ),
        sa.CheckConstraint("unit IN ('kg', 'litre', 'packet')", name="ck_products_unit"),
        sa.CheckConstraint("min_quantity >= 0", name="ck_products_min_qty"),
        sa.CheckConstraint("max_quantity > min_quantity", name="ck_products_max_qty"),
        sa.CheckConstraint("cost_price > 0", name="ck_products_cost_price"),
        sa.CheckConstraint("sale_price > 0", name="ck_products_sale_price"),
    )
    op.create_index(
        "ix_products_name_lower",
        "products",
        [sa.text("lower(name)")],
        unique=True,
    )


def downgrade() -> None:
    op.drop_index("ix_products_name_lower", table_name="products")
    op.drop_table("products")
    op.drop_index("ix_categories_name_lower", table_name="categories")
    op.drop_table("categories")
