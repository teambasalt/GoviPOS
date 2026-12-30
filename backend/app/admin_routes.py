"""Admin Module FastAPI routes for branch lookup and staff account registration.

Reuses Phase 02/03 shared helpers without duplicating validation, hashing, or RBAC logic:
- ``app.core.auth_deps.require_permissions``
- ``app.core.security.hash_password``
- ``app.db.staff_integrity`` (Staff ID generation, email/name/password/branch validation,
  single-role assignment, and ``branches.manager_id`` synchronization)
"""

from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError, SQLAlchemyError
from sqlalchemy.orm import Session

from app.core.auth_deps import AuthenticatedContext, require_permissions
from app.core.security import hash_password
from app.database import get_db
from app.db.staff_integrity import (
    DuplicateStaffError,
    StaffValidationError,
    assign_single_active_role,
    generate_next_staff_id,
    get_role_by_code,
    normalize_and_validate_email,
    validate_branch_for_role,
    validate_password_strength,
    validate_staff_full_name,
)
from app.models.auth import UserAccount, UserStatus
from app.models.branch import Branch, BranchStatus
from app.schemas import (
    SessionBranchResponse,
    StaffRegisterRequest,
    StaffRegisterResponse,
)

router = APIRouter(prefix="/admin", tags=["Admin Staff Management"])


@router.get(
    "/branches",
    response_model=list[SessionBranchResponse],
    summary="List store branches for Admin staff management dropdowns",
)
def list_admin_branches(
    active_only: bool = Query(default=True),
    _ctx: AuthenticatedContext = Depends(require_permissions("BRANCH_VIEW_ALL")),
    db: Session = Depends(get_db),
) -> list[Branch]:
    """Return store branches ordered by ID, filtering to ACTIVE branches by default."""
    try:
        stmt = select(Branch).order_by(Branch.id)
        if active_only:
            stmt = stmt.where(Branch.status == BranchStatus.ACTIVE)
        return list(db.scalars(stmt).all())
    except SQLAlchemyError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Unable to load store branches because the database is unavailable.",
        ) from exc


@router.post(
    "/staff",
    response_model=StaffRegisterResponse,
    status_code=status.HTTP_201_CREATED,
    summary="Register a new staff account with auto-generated Staff ID and assigned role",
)
def register_staff_account(
    payload: StaffRegisterRequest,
    ctx: AuthenticatedContext = Depends(require_permissions("STAFF_REGISTER")),
    db: Session = Depends(get_db),
) -> StaffRegisterResponse:
    """Create a staff account, hash its password with Argon2id, and assign its single active role atomically."""
    try:
        # 1. Validate all inputs using shared Phase 02 staff_integrity helpers.
        role = get_role_by_code(db, payload.role_code)
        full_name = validate_staff_full_name(payload.full_name)
        email = normalize_and_validate_email(db, payload.email)
        validated_password = validate_password_strength(payload.password)
        branch = validate_branch_for_role(db, role.code, payload.branch_id)

        # 2. Auto-generate the next unique EMP-XXXXX Staff ID and hash the password.
        staff_id = generate_next_staff_id(db)
        password_hash = hash_password(validated_password)

        # 3. Create user_accounts + single active user_roles + sync branches.manager_id atomically.
        account = UserAccount(
            staff_id=staff_id,
            full_name=full_name,
            email=email,
            branch_id=branch.id if branch is not None else None,
            password_hash=password_hash,
            status=UserStatus.ACTIVE,
        )
        db.add(account)
        db.flush()

        assign_single_active_role(
            db,
            account=account,
            role_code=role.code,
            branch_id=branch.id if branch is not None else None,
            assigned_by_user_id=ctx.user.id,
        )

        db.commit()
        db.refresh(account)
    except DuplicateStaffError as exc:
        db.rollback()
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail=str(exc),
        ) from exc
    except StaffValidationError as exc:
        db.rollback()
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail=str(exc),
        ) from exc
    except IntegrityError as exc:
        db.rollback()
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail="A staff account with conflicting unique details already exists.",
        ) from exc
    except SQLAlchemyError as exc:
        db.rollback()
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Unable to register staff account because the database is unavailable.",
        ) from exc

    branch_response = (
        SessionBranchResponse.model_validate(branch) if branch is not None else None
    )
    return StaffRegisterResponse(
        staff_id=account.staff_id,
        full_name=account.full_name,
        email=account.email or email,
        account_status=account.status,
        role_code=role.code,
        role_name=role.name,
        branch=branch_response,
        created_at=account.created_at,
        message=f"Staff account {account.staff_id} registered successfully as {role.name}.",
    )
