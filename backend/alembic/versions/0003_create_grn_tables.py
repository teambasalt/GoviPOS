"""Create grn, batches, and stock_movement tables

Revision ID: 0003_create_grn_tables
Revises: 0002_create_products
Create Date: 2026-12-25
"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa

revision: str = "0003_create_grn_tables"
down_revision: Union[str, None] = "0002_create_products"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.create_table(
        "grn",
        sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True, nullable=False),
        sa.Column("grn_no", sa.String(length=32), nullable=True, unique=True),
        # TODO: Add ForeignKey("branches.id") once branches table is created
        sa.Column("branch_id", sa.Integer(), nullable=False),
        sa.Column(
            "supplier_id",
            sa.Integer(),
            sa.ForeignKey("suppliers.id", ondelete="RESTRICT"),
            nullable=False,
        ),
        sa.Column("invoice_no", sa.String(length=100), nullable=False),
        sa.Column("received_date", sa.Date(), nullable=False),
        # TODO: Add ForeignKey("users.id") once users table is created
        sa.Column("created_by", sa.Integer(), nullable=True),
        sa.Column(
            "created_at",
            sa.DateTime(timezone=True),
            nullable=False,
            server_default=sa.func.now(),
        ),
        sa.UniqueConstraint("supplier_id", "invoice_no", name="uq_grn_supplier_invoice"),
    )

    op.create_table(
        "batches",
        sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True, nullable=False),
        sa.Column(
            "grn_id",
            sa.Integer(),
            sa.ForeignKey("grn.id", ondelete="CASCADE"),
            nullable=False,
        ),
        # TODO: Add ForeignKey("branches.id") once branches table is created
        sa.Column("branch_id", sa.Integer(), nullable=False),
        sa.Column(
            "product_id",
            sa.Integer(),
            sa.ForeignKey("products.id", ondelete="RESTRICT"),
            nullable=False,
        ),
        sa.Column("batch_no", sa.String(length=100), nullable=False),
        sa.Column("mfg_date", sa.Date(), nullable=True),
        sa.Column("expiry_date", sa.Date(), nullable=True),
        sa.Column("qty_received", sa.Numeric(12, 2), nullable=False),
        sa.Column("qty_remaining", sa.Numeric(12, 2), nullable=False),
        sa.Column("cost_price", sa.Numeric(12, 2), nullable=False),
        sa.Column("sale_price", sa.Numeric(12, 2), nullable=False),
        sa.CheckConstraint("qty_received > 0", name="ck_batches_qty_received"),
        sa.CheckConstraint("qty_remaining >= 0", name="ck_batches_qty_remaining"),
        sa.CheckConstraint("cost_price > 0", name="ck_batches_cost_price"),
        sa.CheckConstraint("sale_price > 0", name="ck_batches_sale_price"),
    )

    op.create_table(
        "stock_movement",
        sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True, nullable=False),
        sa.Column(
            "batch_id",
            sa.Integer(),
            sa.ForeignKey("batches.id", ondelete="CASCADE"),
            nullable=False,
        ),
        # TODO: Add ForeignKey("branches.id") once branches table is created
        sa.Column("branch_id", sa.Integer(), nullable=False),
        sa.Column("type", sa.String(length=20), nullable=False),
        sa.Column("quantity", sa.Numeric(12, 2), nullable=False),
        # TODO: Add ForeignKey("users.id") once users table is created
        sa.Column("created_by", sa.Integer(), nullable=True),
        sa.Column(
            "created_at",
            sa.DateTime(timezone=True),
            nullable=False,
            server_default=sa.func.now(),
        ),
        sa.CheckConstraint("type IN ('GRN', 'SALE', 'DISPOSAL')", name="ck_stock_movement_type"),
    )


def downgrade() -> None:
    op.drop_table("stock_movement")
    op.drop_table("batches")
    op.drop_table("grn")
