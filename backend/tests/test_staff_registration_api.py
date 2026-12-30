"""Automated integration tests for Stage 1 Staff Registration (GET /admin/branches & POST /admin/staff).

Runs against PostgreSQL ``govipos_test`` and verifies:
- Authentication & RBAC permission enforcement (401 / 403)
- Shared Phase 02 staff_integrity validation & duplicate email rejection (400 / 409)
- Atomic persistence of user_accounts, Argon2id password hash, single active user_roles,
  and branches.manager_id synchronization
- End-to-end login of newly registered staff via POST /auth/login -> correct dashboard_target
"""

from __future__ import annotations

from collections.abc import Generator

from fastapi.testclient import TestClient
import pytest
from sqlalchemy import select, text
from sqlalchemy.orm import Session

from app.core.security import hash_password, verify_password
from app.database import get_db
from app.db.base import Base
from app.db.seed_branches import seed_branches
from app.db.seed_permissions import seed_permissions
from app.db.session import create_db_engine, create_session_factory
from app.db.staff_integrity import (
    assign_single_active_role,
    generate_next_staff_id,
    normalize_and_validate_email,
    validate_password_strength,
    validate_staff_full_name,
)
from app.main import app
from app.models.auth import UserAccount, UserRole, UserStatus
from app.models.branch import Branch, BranchStatus

test_engine = create_db_engine("test")
TestingSessionLocal = create_session_factory("test")


def _override_test_get_db() -> Generator[Session, None, None]:
    db = TestingSessionLocal()
    try:
        yield db
    finally:
        db.close()


@pytest.fixture(autouse=True)
def reset_staff_registration_tables():
    """Seed clean roles, permissions, and branches in govipos_test around each test."""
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


@pytest.fixture()
def client() -> Generator[TestClient, None, None]:
    app.dependency_overrides[get_db] = _override_test_get_db
    try:
        with TestClient(app) as test_client:
            yield test_client
    finally:
        app.dependency_overrides.clear()


def _seed_staff(
    *,
    full_name: str,
    email: str,
    password: str,
    role_code: str,
    branch_id: int | None = None,
) -> str:
    with TestingSessionLocal() as session:
        staff_id = generate_next_staff_id(session)
        account = UserAccount(
            staff_id=staff_id,
            full_name=validate_staff_full_name(full_name),
            email=normalize_and_validate_email(session, email),
            branch_id=branch_id,
            password_hash=hash_password(validate_password_strength(password)),
            status=UserStatus.ACTIVE,
        )
        session.add(account)
        session.flush()
        assign_single_active_role(
            session,
            account=account,
            role_code=role_code,
            branch_id=branch_id,
        )
        session.commit()
        return staff_id


def _login_and_get_token(
    client: TestClient, *, staff_id: str, password: str, role_code: str
) -> str:
    resp = client.post(
        "/auth/login",
        json={"staff_id": staff_id, "password": password, "role_code": role_code},
    )
    assert resp.status_code == 200, resp.text
    return resp.json()["access_token"]


def _get_first_branch_id(active: bool = True) -> int:
    with TestingSessionLocal() as session:
        target_status = BranchStatus.ACTIVE if active else BranchStatus.DEACTIVATED
        branch = session.scalar(
            select(Branch).where(Branch.status == target_status).order_by(Branch.id)
        )
        assert branch is not None
        return branch.id


def test_admin_branches_and_registration_require_auth_and_permissions(client: TestClient):
    # Unauthenticated -> 401
    assert client.get("/admin/branches").status_code == 401
    assert client.post(
        "/admin/staff",
        json={
            "role_code": "CASHIER",
            "full_name": "Nimal Perera",
            "email": "nimal@govipos.lk",
            "branch_id": _get_first_branch_id(active=True),
            "password": "Strong#2026",
        },
    ).status_code == 401

    # Non-Admin (Cashier) lacks BRANCH_VIEW_ALL and STAFF_REGISTER -> 403
    active_branch_id = _get_first_branch_id(active=True)
    cashier_id = _seed_staff(
        full_name="Kasun Silva",
        email="kasun@govipos.lk",
        password="Cashier#2026",
        role_code="CASHIER",
        branch_id=active_branch_id,
    )
    cashier_token = _login_and_get_token(
        client, staff_id=cashier_id, password="Cashier#2026", role_code="CASHIER"
    )
    headers = {"Authorization": f"Bearer {cashier_token}"}

    assert client.get("/admin/branches", headers=headers).status_code == 403
    assert client.post(
        "/admin/staff",
        headers=headers,
        json={
            "role_code": "CASHIER",
            "full_name": "Nimal Perera",
            "email": "nimal@govipos.lk",
            "branch_id": active_branch_id,
            "password": "Strong#2026",
        },
    ).status_code == 403


def test_admin_branches_returns_only_active_branches_by_default(client: TestClient):
    admin_id = _seed_staff(
        full_name="System Administrator",
        email="admin@govipos.lk",
        password="Admin#2026",
        role_code="ADMIN",
        branch_id=None,
    )
    admin_token = _login_and_get_token(
        client, staff_id=admin_id, password="Admin#2026", role_code="ADMIN"
    )

    # Deactivate one seeded branch to verify active_only filtering
    with TestingSessionLocal() as session:
        branches = list(session.scalars(select(Branch).order_by(Branch.id)).all())
        assert len(branches) >= 2
        branches[-1].status = BranchStatus.DEACTIVATED
        session.commit()
        total_count = len(branches)

    headers = {"Authorization": f"Bearer {admin_token}"}
    active_resp = client.get("/admin/branches?active_only=true", headers=headers)
    assert active_resp.status_code == 200
    active_branches = active_resp.json()
    assert len(active_branches) == total_count - 1
    assert all(b["status"] == "ACTIVE" for b in active_branches)

    all_resp = client.get("/admin/branches?active_only=false", headers=headers)
    assert all_resp.status_code == 200
    assert len(all_resp.json()) == total_count


def test_register_staff_validates_inputs_and_rejects_duplicate_email(client: TestClient):
    admin_id = _seed_staff(
        full_name="System Administrator",
        email="admin@govipos.lk",
        password="Admin#2026",
        role_code="ADMIN",
        branch_id=None,
    )
    admin_token = _login_and_get_token(
        client, staff_id=admin_id, password="Admin#2026", role_code="ADMIN"
    )
    headers = {"Authorization": f"Bearer {admin_token}"}
    active_branch_id = _get_first_branch_id(active=True)

    # Missing branch for operational role -> 400
    resp_missing_branch = client.post(
        "/admin/staff",
        headers=headers,
        json={
            "role_code": "CASHIER",
            "full_name": "Nimal Perera",
            "email": "nimal@govipos.lk",
            "branch_id": None,
            "password": "Strong#2026",
        },
    )
    assert resp_missing_branch.status_code == 400
    assert "branch" in resp_missing_branch.json()["detail"].lower()

    # Weak password -> 400
    resp_weak_pw = client.post(
        "/admin/staff",
        headers=headers,
        json={
            "role_code": "CASHIER",
            "full_name": "Nimal Perera",
            "email": "nimal@govipos.lk",
            "branch_id": active_branch_id,
            "password": "weak",
        },
    )
    assert resp_weak_pw.status_code == 400

    # Duplicate email (case-insensitive) -> 409 Conflict
    resp_dup_email = client.post(
        "/admin/staff",
        headers=headers,
        json={
            "role_code": "CASHIER",
            "full_name": "Duplicate User",
            "email": "ADMIN@GOVIPOS.LK",
            "branch_id": active_branch_id,
            "password": "Strong#2026",
        },
    )
    assert resp_dup_email.status_code == 409
    assert "already exists" in resp_dup_email.json()["detail"].lower()


@pytest.mark.parametrize(
    ("role_code", "expected_dashboard", "needs_branch"),
    [
        ("CASHIER", "CASHIER_DASHBOARD", True),
        ("INVENTORY_MANAGER", "INVENTORY_MANAGER_DASHBOARD", True),
        ("BRANCH_MANAGER", "BRANCH_MANAGER_DASHBOARD", True),
        ("ADMIN", "ADMIN_DASHBOARD", False),
    ],
)
def test_register_staff_persists_atomically_and_allows_role_dashboard_login(
    client: TestClient,
    role_code: str,
    expected_dashboard: str,
    needs_branch: bool,
):
    admin_id = _seed_staff(
        full_name="Root Admin",
        email="root.admin@govipos.lk",
        password="Admin#2026",
        role_code="ADMIN",
        branch_id=None,
    )
    admin_token = _login_and_get_token(
        client, staff_id=admin_id, password="Admin#2026", role_code="ADMIN"
    )
    headers = {"Authorization": f"Bearer {admin_token}"}
    branch_id = _get_first_branch_id(active=True) if needs_branch else None
    email = f"new.{role_code.lower()}@govipos.lk"
    raw_password = "GoviStaff#2026"

    reg_resp = client.post(
        "/admin/staff",
        headers=headers,
        json={
            "role_code": role_code,
            "full_name": f"  Test {role_code.title()}  ",
            "email": email.upper(),
            "branch_id": branch_id,
            "password": raw_password,
        },
    )
    assert reg_resp.status_code == 201, reg_resp.text
    body = reg_resp.json()
    generated_staff_id = body["staff_id"]
    assert generated_staff_id.startswith("EMP-")
    assert len(generated_staff_id) == 9
    assert body["email"] == email
    assert body["role_code"] == role_code
    assert body["account_status"] == "ACTIVE"

    # Verify PostgreSQL persistence: Argon2id hash, active UserRole, and branches.manager_id sync
    with TestingSessionLocal() as session:
        account = session.scalar(
            select(UserAccount).where(UserAccount.staff_id == generated_staff_id)
        )
        assert account is not None
        assert account.password_hash != raw_password
        assert verify_password(raw_password, account.password_hash)

        active_roles = list(
            session.scalars(
                select(UserRole).where(
                    UserRole.user_id == account.id,
                    UserRole.is_active.is_(True),
                    UserRole.revoked_at.is_(None),
                )
            ).all()
        )
        assert len(active_roles) == 1
        assert active_roles[0].assigned_by is not None

        if role_code == "BRANCH_MANAGER" and branch_id is not None:
            branch = session.get(Branch, branch_id)
            assert branch is not None
            assert branch.manager_id == account.id

    # End-to-end login with the generated Staff ID & password -> routes to exact role dashboard
    login_resp = client.post(
        "/auth/login",
        json={
            "staff_id": generated_staff_id,
            "password": raw_password,
            "role_code": role_code,
        },
    )
    assert login_resp.status_code == 200, login_resp.text
    login_body = login_resp.json()
    assert login_body["staff_id"] == generated_staff_id
    assert login_body["role_code"] == role_code
    assert login_body["dashboard_target"] == expected_dashboard
    assert login_body["access_token"]
