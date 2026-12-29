"""Automated tests for Phase 03 Subtask 3.2 — FastAPI session, RBAC, and branch-scope guards."""

from __future__ import annotations

from collections.abc import Generator
from datetime import datetime, timedelta, timezone

from fastapi import Depends, FastAPI
from fastapi.testclient import TestClient
import pytest
from sqlalchemy import select, text
from sqlalchemy.orm import Session

from app.core.auth_deps import (
    AUTH_REQUIRED_MESSAGE,
    BRANCH_CHANGED_MESSAGE,
    CROSS_BRANCH_DENIED_MESSAGE,
    DEACTIVATED_BRANCH_MESSAGE,
    EXPIRED_SESSION_MESSAGE,
    INACTIVE_ACCOUNT_MESSAGE,
    INVALID_SESSION_MESSAGE,
    PERMISSION_DENIED_MESSAGE,
    ROLE_CHANGED_MESSAGE,
    SUSPENDED_ACCOUNT_MESSAGE,
    AuthenticatedContext,
    enforce_branch_access,
    get_current_session,
    require_permissions,
    require_roles,
)
from app.core.security import hash_password
from app.core.sessions import (
    SessionRevokeReason,
    create_user_session,
    find_session_by_token,
    revoke_session_by_token,
)
from app.database import get_db
from app.db.base import Base
from app.db.seed_branches import seed_branches
from app.db.seed_permissions import seed_permissions
from app.db.session import create_db_engine, create_session_factory
from app.db.staff_integrity import assign_single_active_role, generate_next_staff_id
from app.models.auth import Role, UserAccount, UserStatus
from app.models.branch import Branch, BranchStatus

test_engine = create_db_engine("test")
TestingSessionLocal = create_session_factory("test")


def _override_test_get_db() -> Generator[Session, None, None]:
    db = TestingSessionLocal()
    try:
        yield db
    finally:
        db.close()


def _build_guard_test_app() -> FastAPI:
    """Create a lightweight FastAPI app exposing endpoints guarded by auth_deps."""
    guard_app = FastAPI()
    guard_app.dependency_overrides[get_db] = _override_test_get_db

    @guard_app.get("/test/me")
    def read_me(ctx: AuthenticatedContext = Depends(get_current_session)):
        return {
            "staff_id": ctx.user.staff_id,
            "role_code": ctx.role.code,
            "branch_code": ctx.branch.branch_code if ctx.branch else None,
            "dashboard_target": ctx.dashboard_target,
            "permissions_count": len(ctx.permissions),
        }

    @guard_app.post("/test/admin-staff")
    def admin_only(
        ctx: AuthenticatedContext = Depends(require_permissions("STAFF_REGISTER")),
    ):
        return {"ok": True, "actor": ctx.user.staff_id}

    @guard_app.post("/test/cashier-checkout")
    def cashier_only(
        ctx: AuthenticatedContext = Depends(
            require_permissions("DASHBOARD_CASHIER_VIEW", "POS_CHECKOUT_EXECUTE")
        ),
    ):
        return {"ok": True, "actor": ctx.user.staff_id}

    @guard_app.get("/test/role-gate")
    def inventory_or_branch_mgr(
        ctx: AuthenticatedContext = Depends(
            require_roles("INVENTORY_MANAGER", "BRANCH_MANAGER")
        ),
    ):
        return {"role": ctx.role.code}

    @guard_app.get("/test/branch-data")
    def branch_scoped_data(
        branch_id: int | None = None,
        ctx: AuthenticatedContext = Depends(get_current_session),
    ):
        resolved_branch_id = enforce_branch_access(ctx, branch_id)
        return {"resolved_branch_id": resolved_branch_id}

    return guard_app


@pytest.fixture(autouse=True)
def reset_auth_deps_tables():
    """Seed clean roles, 26 permissions, and 5 branches in govipos_test around each test."""
    Base.metadata.create_all(bind=test_engine)
    with test_engine.begin() as conn:
        conn.execute(
            text(
                "TRUNCATE TABLE user_sessions, user_roles, user_accounts, "
                "role_permissions, permissions, branches, roles RESTART IDENTITY CASCADE"
            )
        )
        conn.execute(text("SELECT setval('staff_id_seq', 1, false)"))
    with TestingSessionLocal() as session:
        seed_permissions(session)
        seed_branches(session)
    yield
    with test_engine.begin() as conn:
        conn.execute(
            text(
                "TRUNCATE TABLE user_sessions, user_roles, user_accounts, "
                "role_permissions, permissions, branches, roles RESTART IDENTITY CASCADE"
            )
        )
        conn.execute(text("SELECT setval('staff_id_seq', 1, false)"))


def _create_staff_with_session(
    session: Session,
    *,
    full_name: str,
    email: str,
    role_code: str,
    branch_code: str | None,
    ttl_minutes: int = 60,
    issued_at: datetime | None = None,
) -> tuple[UserAccount, str]:
    branch_id: int | None = None
    if branch_code is not None:
        branch = session.scalar(select(Branch).where(Branch.branch_code == branch_code))
        assert branch is not None
        branch_id = branch.id

    user = UserAccount(
        staff_id=generate_next_staff_id(session),
        full_name=full_name,
        email=email,
        password_hash=hash_password("ValidPass#2026"),
        status=UserStatus.ACTIVE,
    )
    session.add(user)
    assignment = assign_single_active_role(
        session,
        account=user,
        role_code=role_code,
        branch_id=branch_id,
    )
    raw_token, _ = create_user_session(
        session,
        user_id=user.id,
        role_id=assignment.role_id,
        branch_id=branch_id,
        ttl_minutes=ttl_minutes,
        now=issued_at,
    )
    session.commit()
    return user, raw_token


def test_get_current_session_succeeds_for_all_four_roles_and_maps_dashboards() -> None:
    """All 4 roles should resolve exact dashboard targets, permissions, and update last_activity_at."""
    guard_app = _build_guard_test_app()
    past_time = datetime.now(timezone.utc) - timedelta(minutes=10)

    expected = [
        ("ADMIN", None, "ADMIN_DASHBOARD", 12),
        ("BRANCH_MANAGER", "BR-PIL-01", "BRANCH_MANAGER_DASHBOARD", 7),
        ("CASHIER", "BR-PIL-01", "CASHIER_DASHBOARD", 7),
        ("INVENTORY_MANAGER", "BR-DAM-02", "INVENTORY_MANAGER_DASHBOARD", 7),
    ]

    with TestClient(guard_app) as client:
        for idx, (role_code, branch_code, expected_dashboard, perm_count) in enumerate(expected, start=1):
            with TestingSessionLocal() as session:
                user, token = _create_staff_with_session(
                    session,
                    full_name=f"Staff Member {idx}",
                    email=f"staff{idx}@govipos.lk",
                    role_code=role_code,
                    branch_code=branch_code,
                    issued_at=past_time,
                )

            resp = client.get("/test/me", headers={"Authorization": f"Bearer {token}"})
            assert resp.status_code == 200
            assert resp.json() == {
                "staff_id": user.staff_id,
                "role_code": role_code,
                "branch_code": branch_code,
                "dashboard_target": expected_dashboard,
                "permissions_count": perm_count,
            }

            with TestingSessionLocal() as verify_db:
                saved_session = find_session_by_token(verify_db, token)
                assert saved_session is not None
                assert saved_session.last_activity_at > past_time


def test_get_current_session_rejects_missing_invalid_logged_out_and_expired_tokens() -> None:
    """Missing, unknown, logged-out, or expired Bearer tokens must return HTTP 401."""
    guard_app = _build_guard_test_app()

    with TestingSessionLocal() as session:
        _, active_token = _create_staff_with_session(
            session,
            full_name="Cashier One",
            email="c1@govipos.lk",
            role_code="CASHIER",
            branch_code="BR-PIL-01",
        )
        _, expired_token = _create_staff_with_session(
            session,
            full_name="Cashier Two",
            email="c2@govipos.lk",
            role_code="CASHIER",
            branch_code="BR-PIL-01",
            ttl_minutes=5,
            issued_at=datetime.now(timezone.utc) - timedelta(minutes=10),
        )
        revoke_session_by_token(session, active_token, reason=SessionRevokeReason.LOGOUT)
        session.commit()

    with TestClient(guard_app) as client:
        # 1. No Authorization header
        no_header = client.get("/test/me")
        assert no_header.status_code == 401
        assert no_header.json()["detail"] == AUTH_REQUIRED_MESSAGE

        # 2. Unknown Bearer token
        bad_token = client.get("/test/me", headers={"Authorization": "Bearer unknown-token-123"})
        assert bad_token.status_code == 401
        assert bad_token.json()["detail"] == INVALID_SESSION_MESSAGE

        # 3. Logged-out session token
        logged_out = client.get("/test/me", headers={"Authorization": f"Bearer {active_token}"})
        assert logged_out.status_code == 401
        assert logged_out.json()["detail"] == INVALID_SESSION_MESSAGE

        # 4. Expired session token -> returns 401 and marks DB row EXPIRED
        expired_resp = client.get("/test/me", headers={"Authorization": f"Bearer {expired_token}"})
        assert expired_resp.status_code == 401
        assert expired_resp.json()["detail"] == EXPIRED_SESSION_MESSAGE

    with TestingSessionLocal() as verify_db:
        exp_row = find_session_by_token(verify_db, expired_token)
        assert exp_row is not None
        assert exp_row.is_active is False
        assert exp_row.revoked_reason == "EXPIRED"


def test_get_current_session_auto_revokes_when_status_role_or_branch_changes() -> None:
    """Mid-session deactivation, suspension, role changes, or branch changes must revoke immediately."""
    guard_app = _build_guard_test_app()

    with TestingSessionLocal() as session:
        u_inactive, tok_inactive = _create_staff_with_session(
            session, full_name="User A", email="ua@govipos.lk", role_code="CASHIER", branch_code="BR-PIL-01"
        )
        u_suspended, tok_suspended = _create_staff_with_session(
            session, full_name="User B", email="ub@govipos.lk", role_code="CASHIER", branch_code="BR-PIL-01"
        )
        u_role_chg, tok_role_chg = _create_staff_with_session(
            session, full_name="User C", email="uc@govipos.lk", role_code="CASHIER", branch_code="BR-PIL-01"
        )
        u_branch_chg, tok_branch_chg = _create_staff_with_session(
            session, full_name="User D", email="ud@govipos.lk", role_code="CASHIER", branch_code="BR-PIL-01"
        )
        _, tok_branch_deact = _create_staff_with_session(
            session, full_name="User E", email="ue@govipos.lk", role_code="CASHIER", branch_code="BR-BAD-05"
        )

        # Apply mid-session administrative changes directly in PostgreSQL:
        db_ua = session.get(UserAccount, u_inactive.id)
        assert db_ua is not None
        db_ua.status = UserStatus.INACTIVE

        db_ub = session.get(UserAccount, u_suspended.id)
        assert db_ub is not None
        db_ub.status = UserStatus.SUSPENDED

        db_uc = session.get(UserAccount, u_role_chg.id)
        pil_branch = session.scalar(select(Branch).where(Branch.branch_code == "BR-PIL-01"))
        assert db_uc is not None and pil_branch is not None
        assign_single_active_role(
            session, account=db_uc, role_code="INVENTORY_MANAGER", branch_id=pil_branch.id
        )

        db_ud = session.get(UserAccount, u_branch_chg.id)
        dam_branch = session.scalar(select(Branch).where(Branch.branch_code == "BR-DAM-02"))
        assert db_ud is not None and dam_branch is not None
        assign_single_active_role(
            session, account=db_ud, role_code="CASHIER", branch_id=dam_branch.id
        )

        bad_branch = session.scalar(select(Branch).where(Branch.branch_code == "BR-BAD-05"))
        assert bad_branch is not None
        bad_branch.status = BranchStatus.DEACTIVATED

        session.commit()

    with TestClient(guard_app) as client:
        r1 = client.get("/test/me", headers={"Authorization": f"Bearer {tok_inactive}"})
        assert r1.status_code == 403 and r1.json()["detail"] == INACTIVE_ACCOUNT_MESSAGE

        r2 = client.get("/test/me", headers={"Authorization": f"Bearer {tok_suspended}"})
        assert r2.status_code == 403 and r2.json()["detail"] == SUSPENDED_ACCOUNT_MESSAGE

        r3 = client.get("/test/me", headers={"Authorization": f"Bearer {tok_role_chg}"})
        assert r3.status_code == 403 and r3.json()["detail"] == ROLE_CHANGED_MESSAGE

        r4 = client.get("/test/me", headers={"Authorization": f"Bearer {tok_branch_chg}"})
        assert r4.status_code == 403 and r4.json()["detail"] == BRANCH_CHANGED_MESSAGE

        r5 = client.get("/test/me", headers={"Authorization": f"Bearer {tok_branch_deact}"})
        assert r5.status_code == 403 and r5.json()["detail"] == DEACTIVATED_BRANCH_MESSAGE

    with TestingSessionLocal() as verify_db:
        for tok, expected_reason in (
            (tok_inactive, "ACCOUNT_DEACTIVATED"),
            (tok_suspended, "ACCOUNT_DEACTIVATED"),
            (tok_role_chg, "ROLE_CHANGED"),
            (tok_branch_chg, "BRANCH_CHANGED"),
            (tok_branch_deact, "BRANCH_DEACTIVATED"),
        ):
            row = find_session_by_token(verify_db, tok)
            assert row is not None
            assert row.is_active is False
            assert row.revoked_reason == expected_reason


def test_require_permissions_require_roles_and_enforce_branch_access() -> None:
    """RBAC and branch guards must enforce least-privilege permissions and branch isolation."""
    guard_app = _build_guard_test_app()

    with TestingSessionLocal() as session:
        pil = session.scalar(select(Branch).where(Branch.branch_code == "BR-PIL-01"))
        dam = session.scalar(select(Branch).where(Branch.branch_code == "BR-DAM-02"))
        assert pil is not None and dam is not None
        pil_id, dam_id = pil.id, dam.id

        _, admin_tok = _create_staff_with_session(
            session, full_name="Admin User", email="admin@govipos.lk", role_code="ADMIN", branch_code=None
        )
        _, cashier_tok = _create_staff_with_session(
            session, full_name="Cashier User", email="cashier@govipos.lk", role_code="CASHIER", branch_code="BR-PIL-01"
        )
        _, inv_tok = _create_staff_with_session(
            session, full_name="Inventory User", email="inv@govipos.lk", role_code="INVENTORY_MANAGER", branch_code="BR-DAM-02"
        )

    with TestClient(guard_app) as client:
        # Admin can access STAFF_REGISTER, but NOT Cashier POS checkout or Inventory/BranchMgr role gate.
        assert client.post("/test/admin-staff", headers={"Authorization": f"Bearer {admin_tok}"}).status_code == 200
        denied_pos = client.post("/test/cashier-checkout", headers={"Authorization": f"Bearer {admin_tok}"})
        assert denied_pos.status_code == 403 and denied_pos.json()["detail"] == PERMISSION_DENIED_MESSAGE
        assert client.get("/test/role-gate", headers={"Authorization": f"Bearer {admin_tok}"}).status_code == 403

        # Cashier can access Cashier checkout, but NOT Admin staff registration.
        assert client.post("/test/cashier-checkout", headers={"Authorization": f"Bearer {cashier_tok}"}).status_code == 200
        assert client.post("/test/admin-staff", headers={"Authorization": f"Bearer {cashier_tok}"}).status_code == 403

        # Inventory Manager passes require_roles("INVENTORY_MANAGER", "BRANCH_MANAGER").
        assert client.get("/test/role-gate", headers={"Authorization": f"Bearer {inv_tok}"}).status_code == 200

        # Branch isolation: Cashier at BR-PIL-01 defaults to pil_id, can access pil_id, and gets 403 on dam_id.
        default_br = client.get("/test/branch-data", headers={"Authorization": f"Bearer {cashier_tok}"})
        assert default_br.status_code == 200 and default_br.json()["resolved_branch_id"] == pil_id

        own_br = client.get(f"/test/branch-data?branch_id={pil_id}", headers={"Authorization": f"Bearer {cashier_tok}"})
        assert own_br.status_code == 200 and own_br.json()["resolved_branch_id"] == pil_id

        other_br = client.get(f"/test/branch-data?branch_id={dam_id}", headers={"Authorization": f"Bearer {cashier_tok}"})
        assert other_br.status_code == 403 and other_br.json()["detail"] == CROSS_BRANCH_DENIED_MESSAGE

        # Global Admin (BRANCH_VIEW_ALL) can inspect both branches freely.
        admin_pil = client.get(f"/test/branch-data?branch_id={pil_id}", headers={"Authorization": f"Bearer {admin_tok}"})
        admin_dam = client.get(f"/test/branch-data?branch_id={dam_id}", headers={"Authorization": f"Bearer {admin_tok}"})
        assert admin_pil.status_code == 200 and admin_pil.json()["resolved_branch_id"] == pil_id
        assert admin_dam.status_code == 200 and admin_dam.json()["resolved_branch_id"] == dam_id
