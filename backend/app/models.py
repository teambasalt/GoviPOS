from datetime import date, datetime
from decimal import Decimal

from sqlalchemy import (
    Boolean,
    CheckConstraint,
    Date,
    DateTime,
    ForeignKey,
    Index,
    Integer,
    Numeric,
    String,
    UniqueConstraint,
    func,
    text,
)
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.database import Base


class Supplier(Base):
    """ORM model for the suppliers table."""

    __tablename__ = "suppliers"
    __table_args__ = (
        Index("ix_suppliers_name_lower", func.lower(text("name")), unique=True),
    )

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    name: Mapped[str] = mapped_column(String(150), nullable=False)
    address: Mapped[str] = mapped_column(String(255), nullable=False)
    contact_number: Mapped[str] = mapped_column(String(15), nullable=False)
    is_active: Mapped[bool] = mapped_column(
        Boolean, nullable=False, server_default=text("true"), default=True
    )
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )


class Category(Base):
    """ORM model for the central product categories table."""

    __tablename__ = "categories"
    __table_args__ = (
        Index("ix_categories_name_lower", func.lower(text("name")), unique=True),
    )

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    name: Mapped[str] = mapped_column(String(100), nullable=False)


class Product(Base):
    """ORM model for the central products catalog table (shared across all branches)."""

    __tablename__ = "products"
    __table_args__ = (
        Index("ix_products_name_lower", func.lower(text("name")), unique=True),
        CheckConstraint("unit IN ('kg', 'litre', 'packet')", name="ck_products_unit"),
        CheckConstraint("min_quantity >= 0", name="ck_products_min_qty"),
        CheckConstraint("max_quantity > min_quantity", name="ck_products_max_qty"),
        CheckConstraint("cost_price > 0", name="ck_products_cost_price"),
        CheckConstraint("sale_price > 0", name="ck_products_sale_price"),
    )

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    name: Mapped[str] = mapped_column(String(150), nullable=False)
    category_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("categories.id", ondelete="RESTRICT"), nullable=False
    )
    unit: Mapped[str] = mapped_column(String(20), nullable=False)
    min_quantity: Mapped[Decimal] = mapped_column(Numeric(12, 2), nullable=False)
    max_quantity: Mapped[Decimal] = mapped_column(Numeric(12, 2), nullable=False)
    cost_price: Mapped[Decimal] = mapped_column(Numeric(12, 2), nullable=False)
    sale_price: Mapped[Decimal] = mapped_column(Numeric(12, 2), nullable=False)
    status: Mapped[str] = mapped_column(
        String(20), nullable=False, server_default=text("'active'"), default="active"
    )
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )

    category: Mapped[Category] = relationship("Category", lazy="joined")


class Grn(Base):
    """ORM model for Goods Received Note header."""

    __tablename__ = "grn"
    __table_args__ = (
        UniqueConstraint("supplier_id", "invoice_no", name="uq_grn_supplier_invoice"),
    )

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    grn_no: Mapped[str | None] = mapped_column(String(32), unique=True, nullable=True)
    # TODO: Add ForeignKey("branches.id") once branches table is created
    branch_id: Mapped[int] = mapped_column(Integer, nullable=False)
    supplier_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("suppliers.id", ondelete="RESTRICT"), nullable=False
    )
    invoice_no: Mapped[str] = mapped_column(String(100), nullable=False)
    received_date: Mapped[date] = mapped_column(Date, nullable=False)
    # TODO: Add ForeignKey("users.id") once users table is created
    created_by: Mapped[int | None] = mapped_column(Integer, nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )

    batches: Mapped[list["Batch"]] = relationship("Batch", back_populates="grn")


class Batch(Base):
    """ORM model for branch stock batches received via GRN."""

    __tablename__ = "batches"
    __table_args__ = (
        CheckConstraint("qty_received > 0", name="ck_batches_qty_received"),
        CheckConstraint("qty_remaining >= 0", name="ck_batches_qty_remaining"),
        CheckConstraint("cost_price > 0", name="ck_batches_cost_price"),
        CheckConstraint("sale_price > 0", name="ck_batches_sale_price"),
    )

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    grn_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("grn.id", ondelete="CASCADE"), nullable=False
    )
    # TODO: Add ForeignKey("branches.id") once branches table is created
    branch_id: Mapped[int] = mapped_column(Integer, nullable=False)
    product_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("products.id", ondelete="RESTRICT"), nullable=False
    )
    batch_no: Mapped[str] = mapped_column(String(100), nullable=False)
    mfg_date: Mapped[date | None] = mapped_column(Date, nullable=True)
    expiry_date: Mapped[date | None] = mapped_column(Date, nullable=True)
    qty_received: Mapped[Decimal] = mapped_column(Numeric(12, 2), nullable=False)
    qty_remaining: Mapped[Decimal] = mapped_column(Numeric(12, 2), nullable=False)
    cost_price: Mapped[Decimal] = mapped_column(Numeric(12, 2), nullable=False)
    sale_price: Mapped[Decimal] = mapped_column(Numeric(12, 2), nullable=False)

    grn: Mapped[Grn] = relationship("Grn", back_populates="batches")


class StockMovement(Base):
    """ORM model for stock movement audit log."""

    __tablename__ = "stock_movement"
    __table_args__ = (
        CheckConstraint("type IN ('GRN', 'SALE', 'DISPOSAL')", name="ck_stock_movement_type"),
    )

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    batch_id: Mapped[int] = mapped_column(
        Integer, ForeignKey("batches.id", ondelete="CASCADE"), nullable=False
    )
    # TODO: Add ForeignKey("branches.id") once branches table is created
    branch_id: Mapped[int] = mapped_column(Integer, nullable=False)
    type: Mapped[str] = mapped_column(String(20), nullable=False)
    quantity: Mapped[Decimal] = mapped_column(Numeric(12, 2), nullable=False)
    # TODO: Add ForeignKey("users.id") once users table is created
    created_by: Mapped[int | None] = mapped_column(Integer, nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
