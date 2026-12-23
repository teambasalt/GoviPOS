"""Authentication-related FastAPI routes (role lookup, credential verification, and account status checks)."""

from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy import select
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Session

from app.core.security import verify_dummy_password, verify_password
from app.database import get_db
from app.models.auth import Role, UserAccount, UserStatus
from app.schemas import CredentialVerifyRequest, CredentialVerifyResponse, RoleResponse

router = APIRouter(prefix="/auth", tags=["Authentication"])

INVALID_CREDENTIALS_MESSAGE = "Invalid Staff ID or password"
INACTIVE_ACCOUNT_MESSAGE = "Your staff account is inactive. Please contact an administrator."
SUSPENDED_ACCOUNT_MESSAGE = (
    "Your staff account is suspended and cannot sign in. Please contact an administrator."
)
NON_PERMITTED_ACCOUNT_MESSAGE = (
    "Your staff account is not permitted to sign in. Please contact an administrator."
)

# Run a dummy hash check when the Staff ID is missing so attackers cannot guess valid IDs by response time.
def verify_staff_credentials(
    db: Session,
    staff_id: str,
    plain_password: str,
) -> UserAccount | None:
    """Reusable credential check: look up a staff account by Staff ID and verify its Argon2id hash.

    Does not check account status, assigned roles, or issue sessions (handled in later functions).
    """
    account = db.scalar(select(UserAccount).where(UserAccount.staff_id == staff_id))
    if account is None:
        verify_dummy_password(plain_password)
        return None
    if not verify_password(plain_password, account.password_hash):
        return None
    return account


def is_account_active(account: UserAccount) -> bool:
    """Return True strictly when the staff account's shared status is ACTIVE."""
    return account.status == UserStatus.ACTIVE


def verify_account_status(account: UserAccount) -> UserAccount:
    """Reusable account status gate reading ``user_accounts.status``.

    Allows only ``UserStatus.ACTIVE`` accounts to proceed and rejects ``INACTIVE``,
    ``SUSPENDED``, or any other non-permitted status with HTTP 403 Forbidden.
    Designed to work seamlessly with future Admin Module activation/deactivation.
    """
    if is_account_active(account):
        return account

    if account.status == UserStatus.INACTIVE:
        detail = INACTIVE_ACCOUNT_MESSAGE
    elif account.status == UserStatus.SUSPENDED:
        detail = SUSPENDED_ACCOUNT_MESSAGE
    else:
        detail = NON_PERMITTED_ACCOUNT_MESSAGE

    raise HTTPException(
        status_code=status.HTTP_403_FORBIDDEN,
        detail=detail,
    )

#list staff roles for login dropdown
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

#verifies staffid + password (argon2id)
@router.post(
    "/verify-credentials",
    response_model=CredentialVerifyResponse,
    summary="Verify Staff ID, password, and active account status",
)
def verify_credentials(
    payload: CredentialVerifyRequest,
    db: Session = Depends(get_db),
) -> CredentialVerifyResponse:
    """Verify Staff ID and Argon2id password hash first, then enforce active account status."""
    try:
        account = verify_staff_credentials(db, payload.staff_id, payload.password)
    except SQLAlchemyError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Unable to verify credentials because the database is unavailable.",
        ) from exc

# Always return the same generic error message for wrong Staff ID or wrong password.
    if account is None:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail=INVALID_CREDENTIALS_MESSAGE,
        )

    verify_account_status(account)

    return CredentialVerifyResponse(
        verified=True,
        staff_id=account.staff_id,
        full_name=account.full_name,
        account_status=account.status,
        message="Staff ID, password, and active account status verified.",
    )
