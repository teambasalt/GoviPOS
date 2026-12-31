from decimal import Decimal

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy import func, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.config import CURRENT_BRANCH_CODE, CURRENT_BRANCH_ID
from app.database import get_db
from app.models import Batch, Category, Grn, Product, StockMovement, Supplier
from app.schemas import (
    CategoryResponse,
    GrnBatchResponse,
    GrnCreate,
    GrnResponse,
    ProductCreate,
    ProductResponse,
    ProductWithStockResponse,
    SupplierCreate,
    SupplierResponse,
)

router = APIRouter(prefix="/suppliers", tags=["Suppliers"])
categories_router = APIRouter(prefix="/categories", tags=["Categories"])
products_router = APIRouter(prefix="/products", tags=["Products"])
grns_router = APIRouter(prefix="/grns", tags=["GRN"])
batches_router = APIRouter(prefix="/batches", tags=["Batches"])


@router.get(
    "",
    response_model=list[SupplierResponse],
    summary="List active agricultural suppliers",
)
def list_suppliers(db: Session = Depends(get_db)):
    return list(
        db.scalars(
            select(Supplier)
            .where(Supplier.is_active.is_(True))
            .order_by(func.lower(Supplier.name))
        )
    )


@router.post(
    "",
    response_model=SupplierResponse,
    status_code=status.HTTP_201_CREATED,
    summary="Register a new agricultural supplier",
)
def create_supplier(payload: SupplierCreate, db: Session = Depends(get_db)):
    # Reject duplicate supplier names (case-insensitive)
    existing = db.scalar(
        select(Supplier).where(func.lower(Supplier.name) == payload.name.lower())
    )
    if existing is not None:
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail=f"A supplier named '{payload.name}' already exists.",
        )

    supplier = Supplier(
        name=payload.name,
        address=payload.address,
        contact_number=payload.contact_number,
    )
    db.add(supplier)
    db.commit()
    db.refresh(supplier)
    return supplier


@categories_router.get(
    "",
    response_model=list[CategoryResponse],
    summary="List product categories",
)
def list_categories(db: Session = Depends(get_db)):
    return list(db.scalars(select(Category).order_by(Category.id)))


@products_router.get(
    "",
    response_model=list[ProductWithStockResponse],
    summary="List active products with current branch stock",
)
def list_active_products(db: Session = Depends(get_db)):
    stock_subquery = (
        select(
            Batch.product_id,
            func.coalesce(func.sum(Batch.qty_remaining), Decimal("0.00")).label("current_stock"),
        )
        .where(Batch.branch_id == CURRENT_BRANCH_ID)
        .group_by(Batch.product_id)
        .subquery()
    )

    rows = db.execute(
        select(
            Product,
            func.coalesce(stock_subquery.c.current_stock, Decimal("0.00")).label("current_stock"),
        )
        .outerjoin(stock_subquery, Product.id == stock_subquery.c.product_id)
        .where(Product.status == "active")
        .order_by(func.lower(Product.name))
    ).all()

    return [
        ProductWithStockResponse(
            id=product.id,
            name=product.name,
            category_id=product.category_id,
            unit=product.unit,
            min_quantity=product.min_quantity,
            max_quantity=product.max_quantity,
            cost_price=product.cost_price,
            sale_price=product.sale_price,
            current_stock=current_stock,
        )
        for product, current_stock in rows
    ]


@products_router.post(
    "",
    response_model=ProductResponse,
    status_code=status.HTTP_201_CREATED,
    summary="Add a new item to the central product catalog",
)
def create_product(payload: ProductCreate, db: Session = Depends(get_db)):
    category = db.get(Category, payload.category_id)
    if category is None:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail="Selected category does not exist.",
        )

    existing = db.scalar(
        select(Product).where(func.lower(Product.name) == payload.name.lower())
    )
    if existing is not None:
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail=f"An item named '{payload.name}' already exists.",
        )

    product = Product(
        name=payload.name,
        category_id=payload.category_id,
        unit=payload.unit,
        min_quantity=payload.min_quantity,
        max_quantity=payload.max_quantity,
        cost_price=payload.cost_price,
        sale_price=payload.sale_price,
        status="active",
    )
    db.add(product)
    db.commit()
    db.refresh(product)
    return product


@grns_router.post(
    "",
    response_model=GrnResponse,
    status_code=status.HTTP_201_CREATED,
    summary="Submit a Goods Received Note (GRN) in a single atomic transaction",
)
def create_grn(payload: GrnCreate, db: Session = Depends(get_db)):
    supplier = db.get(Supplier, payload.supplier_id)
    if supplier is None:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail="Selected supplier does not exist.",
        )

    duplicate_invoice = db.scalar(
        select(Grn).where(
            Grn.supplier_id == payload.supplier_id,
            func.lower(Grn.invoice_no) == payload.invoice_no.lower(),
        )
    )
    if duplicate_invoice is not None:
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail=f"Invoice '{payload.invoice_no}' has already been recorded for this supplier.",
        )

    product_ids = {item.product_id for item in payload.items}
    active_products = {
        p.id: p
        for p in db.scalars(
            select(Product).where(Product.id.in_(product_ids), Product.status == "active")
        )
    }
    if len(active_products) != len(product_ids):
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail="One or more selected products do not exist or are inactive.",
        )

    try:
        grn = Grn(
            branch_id=CURRENT_BRANCH_ID,
            supplier_id=payload.supplier_id,
            invoice_no=payload.invoice_no,
            received_date=payload.received_date,
            created_by=None,
        )
        db.add(grn)
        db.flush()

        # Build GRN number from the database sequence id (never row count + 1)
        grn.grn_no = f"GRN-{CURRENT_BRANCH_CODE}-{grn.id:06d}"

        for item in payload.items:
            batch = Batch(
                grn_id=grn.id,
                branch_id=CURRENT_BRANCH_ID,
                product_id=item.product_id,
                batch_no=item.batch_no,
                mfg_date=item.mfg_date,
                expiry_date=item.expiry_date,
                qty_received=item.qty_received,
                qty_remaining=item.qty_received,
                cost_price=item.cost_price,
                sale_price=item.sale_price,
            )
            db.add(batch)
            db.flush()

            movement = StockMovement(
                batch_id=batch.id,
                branch_id=CURRENT_BRANCH_ID,
                type="GRN",
                quantity=item.qty_received,
                created_by=None,
            )
            db.add(movement)

        db.commit()
        db.refresh(grn)
        return grn
    except IntegrityError as exc:
        db.rollback()
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail=f"Invoice '{payload.invoice_no}' has already been recorded for this supplier.",
        ) from exc
    except Exception:
        db.rollback()
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail="Failed to save GRN. All changes were rolled back.",
        )


@batches_router.get(
    "",
    response_model=list[GrnBatchResponse],
    summary="List all inventory batches",
)
def list_batches(db: Session = Depends(get_db)):
    return list(db.scalars(select(Batch).order_by(Batch.id)))
