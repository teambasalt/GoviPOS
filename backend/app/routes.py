from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.database import get_db
from app.models import Category, Product, Supplier
from app.schemas import (
    CategoryResponse,
    ProductCreate,
    ProductResponse,
    SupplierCreate,
    SupplierResponse,
)

router = APIRouter(prefix="/suppliers", tags=["Suppliers"])
categories_router = APIRouter(prefix="/categories", tags=["Categories"])
products_router = APIRouter(prefix="/products", tags=["Products"])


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
