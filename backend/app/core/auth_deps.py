"""Reusable FastAPI authentication, session-validation, RBAC, and branch-scope dependencies.

Shared across all online protected endpoints:
- Current session & logout endpoints (Phase 03 Subtask 3.3)
- Admin Dashboard summary & branch listing (Phase 04)
- Staff Registration (Phase 05)
- Assign Role & Staff Access Management (Phase 06)
- Cross-module Inventory / Branch Manager / Cashier RBAC & branch isolation (Phase 09)
"""

from __future__ import annotations

from collections.abc import Callable
from dataclasses import dataclass

from fastapi import Depends, HTTPException, status
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Session

from app.core.sessions import (
    SessionRevokeReason,
    find_session_by_token,
    is_session_expired,
    revoke_session,
    touch_session_activity,
)
from app.database import get_db
from app.db.seed_permissions import get_permissions_for_role
from app.db.staff_integrity import (
    StaffValidationError,
    get_active_user_role,
    validate_branch_for_role,
)
from app.models.auth import Role, UserAccount, UserSession, UserStatus
from app.models.branch import Branch

# Reusable HTTPBearer scheme (auto_error=False lets us return consistent 401 JSON messages
# while automatically enabling the "Authorize" lock button in FastAPI Swagger UI).
bearer_scheme = HTTPBearer(auto_error=False)

AUTH_REQUIRED_MESSAGE = "Authentication required. Please sign in."
INVALID_SESSION_MESSAGE = "Session is invalid or has been signed out. Please sign in again."
EXPIRED_SESSION_MESSAGE = "Your session has expired. Please sign in again."
INACTIVE_ACCOUNT_MESSAGE = "Your staff account is inactive. Please contact an administrator."
SUSPENDED_ACCOUNT_MESSAGE = (
    "Your staff account is suspended and cannot sign in. Please contact an administrator."
)
NON_PERMITTED_ACCOUNT_MESSAGE = (
    "Your staff account is not permitted to sign in. Please contact an administrator."
)
ROLE_CHANGED_MESSAGE = (
    "Your assigned role has changed or been revoked. Please sign in again."
)
BRANCH_CHANGED_MESSAGE = (
    "Your assigned store branch has changed. Please sign in again."
)
DEACTIVATED_BRANCH_MESSAGE = (
    "Your assigned store branch is currently deactivated. Please contact an administrator."
)
MISSING_BRANCH_ASSIGNMENT_MESSAGE = (
    "No active store branch is assigned to your staff account. Please contact an administrator."
)
MISSING_DASHBOARD_PERMISSION_MESSAGE = (
    "Your assigned role does not have permission to access its dashboard. Please contact an administrator."
)
PERMISSION_DENIED_MESSAGE = "You do not have permission to perform this action."
CROSS_BRANCH_DENIED_MESSAGE = (
    "Access denied: you can only access data for your assigned store branch."
)

_WWW_AUTH_HEADER = {"WWW-Authenticate": "Bearer"}


@dataclass(frozen=True)
class DashboardAccessRule:
    """Mandatory 1-to-1 mapping between a staff role, its dashboard permission, and UI target."""

    role_code: str
    required_permission: str
    dashboard_target: str


# Canonical 1-to-1 dashboard routing rules enforced by both Login and live session checks.
ROLE_DASHBOARD_RULES: dict[str, DashboardAccessRule] = {
    "ADMIN": DashboardAccessRule(
        role_code="ADMIN",
        required_permission="DASHBOARD_ADMIN_VIEW",
        dashboard_target="ADMIN_DASHBOARD",
    ),
    "BRANCH_MANAGER": DashboardAccessRule(
        role_code="BRANCH_MANAGER",
        required_permission="DASHBOARD_BRANCH_VIEW",
        dashboard_target="BRANCH_MANAGER_DASHBOARD",
    ),
    "CASHIER": DashboardAccessRule(
        role_code="CASHIER",
        required_permission="DASHBOARD_CASHIER_VIEW",
        dashboard_target="CASHIER_DASHBOARD",
    ),
    "INVENTORY_MANAGER": DashboardAccessRule(
        role_code="INVENTORY_MANAGER",
        required_permission="DASHBOARD_INVENTORY_VIEW",
        dashboard_target="INVENTORY_MANAGER_DASHBOARD",
    ),
}


@dataclass(frozen=True)
class AuthenticatedContext:
    """Verified server-side request context injected into protected FastAPI routes."""

    session: UserSession
    user: UserAccount
    role: Role
    branch: Branch | None
    permissions: frozenset[str]
    dashboard_target: str

    def has_permission(self, permission_code: str) -> bool:
        """Return True if the authenticated role holds ``permission_code``."""
        return permission_code.strip().upper() in self.permissions


def check_active_account_status(account: UserAccount) -> UserAccount:
    """Raise HTTP 403 Forbidden if ``account.status`` is not ``UserStatus.ACTIVE``."""
    if account.status == UserStatus.ACTIVE:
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


def verify_branch_access_for_role(
    db: Session,
    role_code: str,
    branch_id: int | None,
) -> Branch | None:
    """Verify branch assignment and ``BranchStatus.ACTIVE`` for login and active sessions."""
    try:
        return validate_branch_for_role(db, role_code, branch_id)
    except StaffValidationError as exc:
        msg = str(exc)
        if "deactivated" in msg.lower():
            detail = DEACTIVATED_BRANCH_MESSAGE
        else:
            detail = MISSING_BRANCH_ASSIGNMENT_MESSAGE
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail=detail,
        ) from exc


def verify_role_dashboard_permission(
    role_code: str,
    permissions: set[str] | frozenset[str],
) -> str:
    """Confirm the verified role holds its mandatory 1-to-1 dashboard permission."""
    normalized_role = (role_code or "").strip().upper()
    rule = ROLE_DASHBOARD_RULES.get(normalized_role)
    if rule is None or rule.required_permission not in permissions:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail=MISSING_DASHBOARD_PERMISSION_MESSAGE,
        )
    return rule.dashboard_target


def get_current_session(
    credentials: HTTPAuthorizationCredentials | None = Depends(bearer_scheme),
    db: Session = Depends(get_db),
) -> AuthenticatedContext:
    """FastAPI dependency validating Bearer token, expiration, live account/role/branch, and permissions."""
    if (
        credentials is None
        or credentials.scheme.lower() != "bearer"
        or not credentials.credentials
        or not credentials.credentials.strip()
    ):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail=AUTH_REQUIRED_MESSAGE,
            headers=_WWW_AUTH_HEADER,
        )

    raw_token = credentials.credentials.strip()

    try:
        user_session = find_session_by_token(db, raw_token)
        if (
            user_session is None
            or not user_session.is_active
            or user_session.revoked_at is not None
        ):
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail=INVALID_SESSION_MESSAGE,
                headers=_WWW_AUTH_HEADER,
            )

        # 1. Enforce server-side session expiration and record EXPIRED reason.
        if is_session_expired(user_session):
            revoke_session(db, user_session, reason=SessionRevokeReason.EXPIRED)
            db.commit()
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail=EXPIRED_SESSION_MESSAGE,
                headers=_WWW_AUTH_HEADER,
            )

        account = db.get(UserAccount, user_session.user_id)
        if account is None:
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail=INVALID_SESSION_MESSAGE,
                headers=_WWW_AUTH_HEADER,
            )

        # 2. Enforce live account status (revoke immediately if deactivated or suspended).
        if account.status != UserStatus.ACTIVE:
            revoke_session(
                db, user_session, reason=SessionRevokeReason.ACCOUNT_DEACTIVATED
            )
            db.commit()
            check_active_account_status(account)

        # 3. Enforce live single active role match (revoke immediately if role changed or revoked).
        active_user_role = get_active_user_role(db, account.id)
        role = db.get(Role, user_session.role_id)
        if (
            active_user_role is None
            or role is None
            or active_user_role.role_id != user_session.role_id
        ):
            revoke_session(db, user_session, reason=SessionRevokeReason.ROLE_CHANGED)
            db.commit()
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail=ROLE_CHANGED_MESSAGE,
            )

        # 4. Enforce live branch match and active branch status.
        if account.branch_id != user_session.branch_id:
            revoke_session(db, user_session, reason=SessionRevokeReason.BRANCH_CHANGED)
            db.commit()
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail=BRANCH_CHANGED_MESSAGE,
            )

        try:
            branch = verify_branch_access_for_role(db, role.code, account.branch_id)
        except HTTPException:
            revoke_session(
                db, user_session, reason=SessionRevokeReason.BRANCH_DEACTIVATED
            )
            db.commit()
            raise

        # 5. Load live RBAC permissions and confirm mandatory dashboard permission.
        permissions = frozenset(get_permissions_for_role(db, role.code))
        dashboard_target = verify_role_dashboard_permission(role.code, permissions)

        # 6. Record latest activity timestamp for the Staff Personnel Directory.
        touch_session_activity(db, user_session)
        db.commit()
    except HTTPException:
        raise
    except SQLAlchemyError as exc:
        db.rollback()
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Unable to validate session because the database is unavailable.",
        ) from exc

    return AuthenticatedContext(
        session=user_session,
        user=account,
        role=role,
        branch=branch,
        permissions=permissions,
        dashboard_target=dashboard_target,
    )


def require_permissions(
    *required_codes: str,
) -> Callable[[AuthenticatedContext], AuthenticatedContext]:
    """Build a FastAPI dependency requiring all specified RBAC permission codes."""
    normalized = tuple(
        code.strip().upper()
        for code in required_codes
        if isinstance(code, str) and code.strip()
    )
    if not normalized:
        raise ValueError("require_permissions() requires at least one permission code.")

    def _permission_dependency(
        ctx: AuthenticatedContext = Depends(get_current_session),
    ) -> AuthenticatedContext:
        for perm_code in normalized:
            if perm_code not in ctx.permissions:
                raise HTTPException(
                    status_code=status.HTTP_403_FORBIDDEN,
                    detail=PERMISSION_DENIED_MESSAGE,
                )
        return ctx

    return _permission_dependency


def require_roles(
    *allowed_role_codes: str,
) -> Callable[[AuthenticatedContext], AuthenticatedContext]:
    """Build a FastAPI dependency restricting access to one or more canonical role codes."""
    normalized = frozenset(
        code.strip().upper()
        for code in allowed_role_codes
        if isinstance(code, str) and code.strip()
    )
    if not normalized:
        raise ValueError("require_roles() requires at least one role code.")

    def _role_dependency(
        ctx: AuthenticatedContext = Depends(get_current_session),
    ) -> AuthenticatedContext:
        if ctx.role.code not in normalized:
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail=PERMISSION_DENIED_MESSAGE,
            )
        return ctx

    return _role_dependency


def enforce_branch_access(
    ctx: AuthenticatedContext,
    target_branch_id: int | None = None,
) -> int | None:
    """Enforce branch-level data isolation for operational roles while allowing global ADMIN scope.

    - Global roles with ``BRANCH_VIEW_ALL`` (e.g., ``ADMIN``) may inspect any ``target_branch_id``.
    - Operational roles (``BRANCH_MANAGER``, ``CASHIER``, ``INVENTORY_MANAGER``) are restricted
      strictly to ``ctx.branch.id`` (defaulting to their own branch when ``target_branch_id`` is omitted).
    """
    if "BRANCH_VIEW_ALL" in ctx.permissions:
        return target_branch_id

    if ctx.branch is None:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail=MISSING_BRANCH_ASSIGNMENT_MESSAGE,
        )

    if target_branch_id is None:
        return ctx.branch.id

    if target_branch_id != ctx.branch.id:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail=CROSS_BRANCH_DENIED_MESSAGE,
        )

    return ctx.branch.id
