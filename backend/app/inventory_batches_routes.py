"""Inventory Manager 'All Product Details' FastAPI routes."""

from __future__ import annotations

from datetime import date, datetime, timedelta
from enum import Enum
from zoneinfo import ZoneInfo

from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy import func, or_, select
from sqlalchemy.orm import Session

from app.config import (
    CURRENT_BRANCH_ID,
    DEFAULT_BATCH_PAGE_SIZE,
    EXPIRING_SOON_DAYS,
    STORE_TIMEZONE,
)
from app.database import get_db
from app.models import Batch, Category, Product
from app.schemas import (
    BatchDetailItemResponse,
    BatchPageResponse,
    BatchSummaryResponse,
    BatchUpdateRequest,
    GrnBatchResponse,
)

router = APIRouter(prefix="/inventory/batches", tags=["Inventory Batches"])


class StockFilter(str, Enum):
    ALL = "all"
    LOW_STOCK = "low_stock"
    EXPIRING_SOON = "expiring_soon"
    EXPIRED = "expired"


def get_store_today() -> date:
    """Return today's date in the configured store timezone (Asia/Colombo)."""
    return datetime.now(ZoneInfo(STORE_TIMEZONE)).date()


def is_low_stock_expr():
    """Single source of truth for the low-stock rule: qty_remaining < min_quantity."""
    return Batch.qty_remaining < Product.min_quantity


def _active_branch_filter():
    # TODO: Replace CURRENT_BRANCH_ID with the authenticated user's branch_id once branches is ready.
    return (Batch.qty_remaining > 0) & (Batch.branch_id == CURRENT_BRANCH_ID)


@router.get(
    "/summary",
    response_model=BatchSummaryResponse,
    summary="Get active, low-stock, and expired batch counts",
)
def get_batches_summary(db: Session = Depends(get_db)):
    today = get_store_today()
    row = db.execute(
        select(
            func.count().label("total_batches"),
            func.count().filter(is_low_stock_expr()).label("low_stock_batches"),
            func.count().filter(Batch.expiry_date < today).label("expired_batches"),
        )
        .select_from(Batch)
        .join(Product, Product.id == Batch.product_id)
        .where(_active_branch_filter())
    ).one()

    return BatchSummaryResponse(
        total_batches=row.total_batches or 0,
        low_stock_batches=row.low_stock_batches or 0,
        expired_batches=row.expired_batches or 0,
    )


@router.get(
    "",
    response_model=BatchPageResponse,
    summary="List active batches with search, category/stock filters, and pagination",
)
def list_inventory_batches(
    search: str = Query(default="", description="Partial match on item name or batch number"),
    category_id: int | None = Query(default=None, ge=1),
    stock: StockFilter = Query(default=StockFilter.ALL),
    page: int = Query(default=1, ge=1),
    page_size: int = Query(default=DEFAULT_BATCH_PAGE_SIZE, ge=1, le=100),
    db: Session = Depends(get_db),
):
    today = get_store_today()
    soon_cutoff = today + timedelta(days=EXPIRING_SOON_DAYS)

    filters = [_active_branch_filter()]

    cleaned_search = search.strip()
    if cleaned_search:
        pattern = f"%{cleaned_search}%"
        filters.append(or_(Product.name.ilike(pattern), Batch.batch_no.ilike(pattern)))

    if category_id is not None:
        filters.append(Product.category_id == category_id)

    if stock == StockFilter.LOW_STOCK:
        filters.append(is_low_stock_expr())
    elif stock == StockFilter.EXPIRED:
        filters.append(Batch.expiry_date.is_not(None) & (Batch.expiry_date < today))
    elif stock == StockFilter.EXPIRING_SOON:
        filters.append(
            Batch.expiry_date.is_not(None)
            & (Batch.expiry_date >= today)
            & (Batch.expiry_date <= soon_cutoff)
        )

    total = db.scalar(
        select(func.count())
        .select_from(Batch)
        .join(Product, Product.id == Batch.product_id)
        .join(Category, Category.id == Product.category_id)
        .where(*filters)
    ) or 0

    rows = db.execute(
        select(
            Batch.id,
            Batch.batch_no,
            Product.name.label("item_name"),
            Category.name.label("category"),
            Product.category_id,
            Batch.qty_received,
            Batch.qty_remaining,
            Product.unit,
            Product.min_quantity,
            Batch.mfg_date,
            Batch.expiry_date,
            Batch.cost_price,
            Batch.sale_price,
            is_low_stock_expr().label("is_low_stock"),
        )
        .select_from(Batch)
        .join(Product, Product.id == Batch.product_id)
        .join(Category, Category.id == Product.category_id)
        .where(*filters)
        .order_by(Batch.expiry_date.asc().nulls_last(), Batch.id.asc())
        .limit(page_size)
        .offset((page - 1) * page_size)
    ).all()

    items = [
        BatchDetailItemResponse(
            id=r.id,
            batch_no=r.batch_no,
            item_name=r.item_name,
            category=r.category,
            category_id=r.category_id,
            qty_received=r.qty_received,
            qty_remaining=r.qty_remaining,
            unit=r.unit,
            min_quantity=r.min_quantity,
            mfg_date=r.mfg_date,
            expiry_date=r.expiry_date,
            cost_price=r.cost_price,
            sale_price=r.sale_price,
            is_low_stock=bool(r.is_low_stock),
        )
        for r in rows
    ]

    return BatchPageResponse(
        items=items,
        total=total,
        page=page,
        page_size=page_size,
    )


@router.patch(
    "/{batch_id}",
    response_model=GrnBatchResponse,
    summary="Update editable batch metadata (batch_no, mfg_date, expiry_date, sale_price)",
)
def update_batch(
    batch_id: int,
    payload: BatchUpdateRequest,
    db: Session = Depends(get_db),
):
    batch = db.scalar(
        select(Batch).where(
            Batch.id == batch_id,
            Batch.branch_id == CURRENT_BRANCH_ID,
        )
    )
    if batch is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=f"Batch #{batch_id} was not found.",
        )

    batch.batch_no = payload.batch_no
    batch.mfg_date = payload.mfg_date
    batch.expiry_date = payload.expiry_date
    batch.sale_price = payload.sale_price

    db.commit()
    db.refresh(batch)
    return batch
