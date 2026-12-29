"""Authentication-related FastAPI routes (role lookup, credential verification, login, session check, and logout)."""

from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy import select
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Session

from app.core.auth_deps import (
    AuthenticatedContext,
    get_current_session,
    verify_branch_access_for_role,
    verify_role_dashboard_permission,
)
from app.core.security import (
    hash_password,
    needs_rehash,
    verify_dummy_password,
    verify_password,
)
from app.core.sessions import (
    SessionRevokeReason,
    create_user_session,
    revoke_session,
)
from app.database import get_db
from app.db.seed_permissions import get_permissions_for_role
from app.models.auth import Role, UserAccount, UserRole, UserStatus
from app.models.branch import Branch
from app.schemas import (
    AuthenticatedSessionResponse,
    CredentialVerifyRequest,
    CredentialVerifyResponse,
    LoginSessionResponse,
    LogoutResponse,
    RoleResponse,
    SessionBranchResponse,
)

router = APIRouter(prefix="/auth", tags=["Authentication"])

INVALID_CREDENTIALS_MESSAGE = "Invalid Staff ID or password"
INACTIVE_ACCOUNT_MESSAGE = "Your staff account is inactive. Please contact an administrator."
SUSPENDED_ACCOUNT_MESSAGE = (
    "Your staff account is suspended and cannot sign in. Please contact an administrator."
)
NON_PERMITTED_ACCOUNT_MESSAGE = (
    "Your staff account is not permitted to sign in. Please contact an administrator."
)
ROLE_MISMATCH_MESSAGE = (
    "Selected role does not match the role assigned to your staff account."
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


# Check that the selected role is actively assigned and not revoked for this staff account.
def verify_assigned_role(
    db: Session,
    account: UserAccount,
    selected_role_code: str,
) -> Role:
    """Reusable role-assignment gate reading ``user_roles`` and ``roles``.

    Verifies that ``account`` holds an active, unrevoked ``UserRole`` record matching
    ``selected_role_code``. Reusable for future Admin Module role management and
    dashboard authorization without creating sessions yet.
    """
    normalized_code = selected_role_code.strip().upper()
    assigned_role = db.scalar(
        select(Role)
        .join(UserRole, UserRole.role_id == Role.id)
        .where(
            UserRole.user_id == account.id,
            UserRole.is_active.is_(True),
            UserRole.revoked_at.is_(None),
            Role.code == normalized_code,
        )
    )
    if assigned_role is None:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail=ROLE_MISMATCH_MESSAGE,
        )
    return assigned_role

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
    summary="Verify Staff ID, password, active account status, and assigned role",
)
def verify_credentials(
    payload: CredentialVerifyRequest,
    db: Session = Depends(get_db),
) -> CredentialVerifyResponse:
    """Verify Staff ID and password first, then enforce active account status and assigned role."""
    try:
        account = verify_staff_credentials(db, payload.staff_id, payload.password)
        if account is None:
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail=INVALID_CREDENTIALS_MESSAGE,
            )

        # Verify account status and assigned role only after valid credentials.
        verify_account_status(account)
        assigned_role = verify_assigned_role(db, account, payload.role_code)
    except SQLAlchemyError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Unable to verify credentials because the database is unavailable.",
        ) from exc

    return CredentialVerifyResponse(
        verified=True,
        staff_id=account.staff_id,
        full_name=account.full_name,
        account_status=account.status,
        role_code=assigned_role.code,
        role_name=assigned_role.name,
        message=f"Login successful. Redirecting to {assigned_role.name} Dashboard.",
    )


def _build_session_branch_response(
    branch: Branch | None,
) -> SessionBranchResponse | None:
    """Convert an optional SQLAlchemy Branch object into a SessionBranchResponse."""
    if branch is None:
        return None
    return SessionBranchResponse.model_validate(branch)


@router.post(
    "/login",
    response_model=LoginSessionResponse,
    summary="Authenticate a staff member, enforce RBAC & branch rules, and create a session",
)
def login_staff_session(
    payload: CredentialVerifyRequest,
    db: Session = Depends(get_db),
) -> LoginSessionResponse:
    """Unified login endpoint for all four staff roles and future Quick Login switching."""
    try:
        # 1. Verify Staff ID and Argon2id password first (timing-safe for unknown IDs).
        account = verify_staff_credentials(db, payload.staff_id, payload.password)
        if account is None:
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail=INVALID_CREDENTIALS_MESSAGE,
            )

        # Upgrade stored Argon2id parameters transparently if security settings changed.
        if needs_rehash(account.password_hash):
            account.password_hash = hash_password(payload.password)

        # 2. Enforce ACTIVE account status and matching active role assignment.
        verify_account_status(account)
        assigned_role = verify_assigned_role(db, account, payload.role_code)

        # 3. Enforce branch assignment and ACTIVE branch status for the verified role.
        branch = verify_branch_access_for_role(db, assigned_role.code, account.branch_id)

        # 4. Load live RBAC permissions and confirm mandatory 1-to-1 dashboard permission.
        permission_set = get_permissions_for_role(db, assigned_role.code)
        dashboard_target = verify_role_dashboard_permission(
            assigned_role.code, permission_set
        )
        sorted_permissions = sorted(permission_set)

        # 5. Create and persist a server-side session storing only SHA-256(token).
        raw_token, user_session = create_user_session(
            db,
            user_id=account.id,
            role_id=assigned_role.id,
            branch_id=account.branch_id,
        )
        db.commit()
    except HTTPException:
        if hasattr(db, "rollback"):
            db.rollback()
        raise
    except SQLAlchemyError as exc:
        if hasattr(db, "rollback"):
            db.rollback()
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Unable to complete sign-in because the database is unavailable.",
        ) from exc

    return LoginSessionResponse(
        access_token=raw_token,
        token_type="bearer",
        staff_id=account.staff_id,
        full_name=account.full_name,
        email=account.email,
        account_status=account.status,
        role_code=assigned_role.code,
        role_name=assigned_role.name,
        branch=_build_session_branch_response(branch),
        permissions=sorted_permissions,
        dashboard_target=dashboard_target,
        expires_at=user_session.expires_at,
        message=f"Login successful. Redirecting to {assigned_role.name} Dashboard.",
    )


@router.get(
    "/me",
    response_model=AuthenticatedSessionResponse,
    summary="Validate the current Bearer session and return live staff profile and permissions",
)
def get_authenticated_session_profile(
    ctx: AuthenticatedContext = Depends(get_current_session),
) -> AuthenticatedSessionResponse:
    """Return the active staff session context after re-verifying status, role, and branch."""
    return AuthenticatedSessionResponse(
        staff_id=ctx.user.staff_id,
        full_name=ctx.user.full_name,
        email=ctx.user.email,
        account_status=ctx.user.status,
        role_code=ctx.role.code,
        role_name=ctx.role.name,
        branch=_build_session_branch_response(ctx.branch),
        permissions=sorted(ctx.permissions),
        dashboard_target=ctx.dashboard_target,
        expires_at=ctx.session.expires_at,
    )

#api key for loggout 
@router.post(
    "/logout",
    response_model=LogoutResponse,
    summary="Revoke the current Bearer session on the server",
)
def logout_staff_session(
    ctx: AuthenticatedContext = Depends(get_current_session),
    db: Session = Depends(get_db),
) -> LogoutResponse:
    """Invalidate the caller's active session immediately so its token cannot be reused."""
    try:
        revoke_session(db, ctx.session, reason=SessionRevokeReason.LOGOUT)
        db.commit()
    except SQLAlchemyError as exc:
        if hasattr(db, "rollback"):
            db.rollback()
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Unable to complete sign-out because the database is unavailable.",
        ) from exc

    return LogoutResponse(
        logged_out=True,
        message="Signed out successfully.",
    )
