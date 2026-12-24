from datetime import datetime
from decimal import Decimal

from sqlalchemy import (
    Boolean,
    CheckConstraint,
    DateTime,
    ForeignKey,
    Index,
    Integer,
    Numeric,
    String,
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
