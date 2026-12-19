from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.database import get_db
from app.models import Supplier
from app.schemas import SupplierCreate, SupplierResponse

router = APIRouter(prefix="/suppliers", tags=["Suppliers"])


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
