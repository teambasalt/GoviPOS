"""Authentication-related FastAPI routes (starting with Function 01 role lookup)."""

from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy import select
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Session

from app.database import get_db
from app.models.auth import Role
from app.schemas import RoleResponse

router = APIRouter(prefix="/auth", tags=["Authentication"])


@router.get(
    "/roles",
    response_model=list[RoleResponse],
    summary="List available staff roles for the login selector",
)
def list_roles(db: Session = Depends(get_db)) -> list[Role]:
    """Return all staff roles from PostgreSQL ordered consistently by ID."""
    try:
        roles = db.scalars(select(Role).order_by(Role.id)).all()# the login dropdown displays them consistently.
    except SQLAlchemyError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Unable to load staff roles because the database is unavailable.",
        ) from exc

    return list(roles)
