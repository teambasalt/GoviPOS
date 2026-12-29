"""Automated integration tests for Phase 03 Subtask 3.3 — POST /auth/login, GET /auth/me, and POST /auth/logout."""

from __future__ import annotations

from collections.abc import Generator

from fastapi.testclient import TestClient
import pytest
from sqlalchemy import func, select, text
from sqlalchemy.exc import OperationalError
from sqlalchemy.orm import Session

from app.auth_routes import (
    INACTIVE_ACCOUNT_MESSAGE,
    INVALID_CREDENTIALS_MESSAGE,
    ROLE_MISMATCH_MESSAGE,
    SUSPENDED_ACCOUNT_MESSAGE,
)
from app.core.auth_deps import (
    AUTH_REQUIRED_MESSAGE,
    DEACTIVATED_BRANCH_MESSAGE,
    INVALID_SESSION_MESSAGE,
    MISSING_BRANCH_ASSIGNMENT_MESSAGE,
    MISSING_DASHBOARD_PERMISSION_MESSAGE,
)
from app.core.security import hash_password, verify_password
from app.core.sessions import find_session_by_token, hash_session_token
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
from app.models.auth import (
    Permission,
    Role,
    RolePermission,
    UserAccount,
    UserSession,
    UserStatus,
)
from app.models.branch import Branch, BranchStatus

test_engine = create_db_engine("test")
TestingSessionLocal = create_session_factory("test")


def _override_test_get_db() -> Generator[Session, None, None]:
    """Yield a database session connected to govipos_test."""
    db = TestingSessionLocal()
    try:
        yield db
    finally:
        db.close()


class _DisconnectedSession:
    """Stub database session simulating a PostgreSQL outage during sign-in."""

    def scalar(self, *_args, **_kwargs):
        raise OperationalError(
            statement="SELECT user_accounts.id FROM user_accounts WHERE staff_id = :staff_id",
            params={},
            orig=OSError("Simulated PostgreSQL connection failure"),
        )

    def rollback(self) -> None:
        pass


@pytest.fixture(autouse=True)
def reset_auth_endpoint_tables():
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


@pytest.fixture()
def test_client() -> Generator[TestClient, None, None]:
    """Provide a FastAPI TestClient wired to govipos_test and restore dependency overrides afterwards."""
    previous_override = app.dependency_overrides.get(get_db)
    app.dependency_overrides[get_db] = _override_test_get_db
    try:
        with TestClient(app) as client:
            yield client
    finally:
        if previous_override is not None:
            app.dependency_overrides[get_db] = previous_override
        else:
            app.dependency_overrides.pop(get_db, None)


def _register_staff_account(
    session: Session,
    *,
    full_name: str,
    email: str,
    plain_password: str,
    role_code: str,
    branch_code: str | None,
    status: UserStatus = UserStatus.ACTIVE,
) -> UserAccount:
    """Create a staff member using the exact Phase 02 helpers that Staff Registration will use."""
    branch_id: int | None = None
    if branch_code is not None:
        branch = session.scalar(select(Branch).where(Branch.branch_code == branch_code))
        assert branch is not None
        branch_id = branch.id

    validated_name = validate_staff_full_name(full_name)
    validated_email = normalize_and_validate_email(session, email)
    validate_password_strength(plain_password)

    account = UserAccount(
        staff_id=generate_next_staff_id(session),
        full_name=validated_name,
        email=validated_email,
        password_hash=hash_password(plain_password),
        status=status,
    )
    session.add(account)
    assign_single_active_role(
        session,
        account=account,
        role_code=role_code,
        branch_id=branch_id,
    )
    session.commit()
    session.refresh(account)
    return account


def test_login_me_and_logout_full_lifecycle_across_all_four_roles(
    test_client: TestClient,
) -> None:
    """All 4 roles must sign in, inspect GET /auth/me, and immediately invalidate on POST /auth/logout."""
    role_cases = [
        ("ADMIN", "Admin", None, "ADMIN_DASHBOARD", "DASHBOARD_ADMIN_VIEW", 12),
        (
            "BRANCH_MANAGER",
            "Branch Manager",
            "BR-PIL-01",
            "BRANCH_MANAGER_DASHBOARD",
            "DASHBOARD_BRANCH_VIEW",
            7,
        ),
        (
            "CASHIER",
            "Cashier",
            "BR-KUR-03",
            "CASHIER_DASHBOARD",
            "DASHBOARD_CASHIER_VIEW",
            7,
        ),
        (
            "INVENTORY_MANAGER",
            "Inventory Manager",
            "BR-DAM-02",
            "INVENTORY_MANAGER_DASHBOARD",
            "DASHBOARD_INVENTORY_VIEW",
            7,
        ),
    ]

    for idx, (
        role_code,
        role_name,
        branch_code,
        expected_dashboard,
        expected_dash_perm,
        expected_perm_count,
    ) in enumerate(role_cases, start=1):
        password = f"GoviSecure#{idx}026"
        with TestingSessionLocal() as session:
            account = _register_staff_account(
                session,
                full_name=f"Staff User {idx}",
                email=f"user{idx}@govipos.lk",
                plain_password=password,
                role_code=role_code,
                branch_code=branch_code,
            )
            staff_id = account.staff_id

        # 1. POST /auth/login issues an opaque Bearer token and stores only SHA-256(token) in PostgreSQL.
        login_resp = test_client.post(
            "/auth/login",
            json={
                "staff_id": f"  {staff_id.lower()}  ",
                "password": password,
                "role_code": f"  {role_code.lower()}  ",
            },
        )
        assert login_resp.status_code == 200
        login_body = login_resp.json()

        raw_token = login_body["access_token"]
        assert isinstance(raw_token, str) and len(raw_token) >= 32
        assert login_body["token_type"] == "bearer"
        assert login_body["staff_id"] == staff_id
        assert login_body["full_name"] == f"Staff User {idx}"
        assert login_body["email"] == f"user{idx}@govipos.lk"
        assert login_body["account_status"] == "ACTIVE"
        assert login_body["role_code"] == role_code
        assert login_body["role_name"] == role_name
        assert login_body["dashboard_target"] == expected_dashboard
        assert expected_dash_perm in login_body["permissions"]
        assert len(login_body["permissions"]) == expected_perm_count
        assert login_body["permissions"] == sorted(login_body["permissions"])
        assert (
            login_body["message"]
            == f"Login successful. Redirecting to {role_name} Dashboard."
        )

        if branch_code is None:
            assert login_body["branch"] is None
        else:
            assert login_body["branch"] is not None
            assert login_body["branch"]["branch_code"] == branch_code
            assert login_body["branch"]["status"] == "ACTIVE"

        with TestingSessionLocal() as verify_db:
            db_session = find_session_by_token(verify_db, raw_token)
            assert db_session is not None
            assert db_session.token_hash == hash_session_token(raw_token)
            assert db_session.token_hash != raw_token
            assert db_session.is_active is True

        # 2. GET /auth/me returns the same live profile, role, branch, and permissions.
        auth_headers = {"Authorization": f"Bearer {raw_token}"}
        me_resp = test_client.get("/auth/me", headers=auth_headers)
        assert me_resp.status_code == 200
        me_body = me_resp.json()
        assert "access_token" not in me_body
        assert me_body["staff_id"] == staff_id
        assert me_body["role_code"] == role_code
        assert me_body["dashboard_target"] == expected_dashboard
        assert me_body["permissions"] == login_body["permissions"]
        assert me_body["branch"] == login_body["branch"]

        # 3. POST /auth/logout revokes the server-side session with reason LOGOUT.
        logout_resp = test_client.post("/auth/logout", headers=auth_headers)
        assert logout_resp.status_code == 200
        assert logout_resp.json() == {
            "logged_out": True,
            "message": "Signed out successfully.",
        }

        with TestingSessionLocal() as verify_db:
            revoked_row = find_session_by_token(verify_db, raw_token)
            assert revoked_row is not None
            assert revoked_row.is_active is False
            assert revoked_row.revoked_at is not None
            assert revoked_row.revoked_reason == "LOGOUT"

        # 4. Reusing the logged-out token on GET /auth/me or POST /auth/logout is rejected with 401.
        me_after_logout = test_client.get("/auth/me", headers=auth_headers)
        assert me_after_logout.status_code == 401
        assert me_after_logout.json() == {"detail": INVALID_SESSION_MESSAGE}

        second_logout = test_client.post("/auth/logout", headers=auth_headers)
        assert second_logout.status_code == 401
        assert second_logout.json() == {"detail": INVALID_SESSION_MESSAGE}


def test_login_upgrades_argon2_hash_transparently_when_rehash_is_needed(
    test_client: TestClient,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    """When needs_rehash returns True, POST /auth/login should upgrade password_hash atomically."""
    password = "UpgradeHash#2026"
    with TestingSessionLocal() as session:
        account = _register_staff_account(
            session,
            full_name="Priyantha Kumara",
            email="priyantha@govipos.lk",
            plain_password=password,
            role_code="CASHIER",
            branch_code="BR-PIL-01",
        )
        original_hash = account.password_hash
        staff_id = account.staff_id

    monkeypatch.setattr("app.auth_routes.needs_rehash", lambda _stored_hash: True)

    resp = test_client.post(
        "/auth/login",
        json={"staff_id": staff_id, "password": password, "role_code": "CASHIER"},
    )
    assert resp.status_code == 200

    with TestingSessionLocal() as verify_db:
        updated = verify_db.scalar(
            select(UserAccount).where(UserAccount.staff_id == staff_id)
        )
        assert updated is not None
        assert updated.password_hash != original_hash
        assert verify_password(password, updated.password_hash) is True


def test_login_rejects_invalid_credentials_status_role_branch_and_missing_dashboard_permission(
    test_client: TestClient,
) -> None:
    """Failed login attempts must enforce security order and never leave active sessions behind."""
    password = "StrongLogin#2026"
    with TestingSessionLocal() as session:
        active_cashier = _register_staff_account(
            session,
            full_name="Active Cashier",
            email="active.cashier@govipos.lk",
            plain_password=password,
            role_code="CASHIER",
            branch_code="BR-PIL-01",
        )
        inactive_cashier = _register_staff_account(
            session,
            full_name="Inactive Cashier",
            email="inactive.cashier@govipos.lk",
            plain_password=password,
            role_code="CASHIER",
            branch_code="BR-PIL-01",
            status=UserStatus.INACTIVE,
        )
        suspended_mgr = _register_staff_account(
            session,
            full_name="Suspended Manager",
            email="suspended.mgr@govipos.lk",
            plain_password=password,
            role_code="BRANCH_MANAGER",
            branch_code="BR-DAM-02",
            status=UserStatus.SUSPENDED,
        )
        deactivated_branch_inv = _register_staff_account(
            session,
            full_name="Badulla Inventory",
            email="badulla.inv@govipos.lk",
            plain_password=password,
            role_code="INVENTORY_MANAGER",
            branch_code="BR-BAD-05",
        )
        unassigned_branch_cashier = _register_staff_account(
            session,
            full_name="Unassigned Cashier",
            email="unassigned.cashier@govipos.lk",
            plain_password=password,
            role_code="CASHIER",
            branch_code="BR-MAT-04",
        )

        # Deactivate BR-BAD-05 and clear branch_id on unassigned_branch_cashier to test branch gates.
        badulla = session.scalar(select(Branch).where(Branch.branch_code == "BR-BAD-05"))
        assert badulla is not None
        badulla.status = BranchStatus.DEACTIVATED

        db_unassigned = session.get(UserAccount, unassigned_branch_cashier.id)
        assert db_unassigned is not None
        db_unassigned.branch_id = None
        session.commit()

        active_id = active_cashier.staff_id
        inactive_id = inactive_cashier.staff_id
        suspended_id = suspended_mgr.staff_id
        deact_branch_id = deactivated_branch_inv.staff_id
        unassigned_id = unassigned_branch_cashier.staff_id

    # 1. Wrong password and unknown Staff ID both return identical generic 401.
    wrong_pw = test_client.post(
        "/auth/login",
        json={"staff_id": active_id, "password": "WrongPassword#1", "role_code": "CASHIER"},
    )
    unknown_id = test_client.post(
        "/auth/login",
        json={"staff_id": "EMP-99999", "password": password, "role_code": "CASHIER"},
    )
    assert wrong_pw.status_code == 401
    assert wrong_pw.json() == {"detail": INVALID_CREDENTIALS_MESSAGE}
    assert unknown_id.status_code == 401
    assert unknown_id.json() == {"detail": INVALID_CREDENTIALS_MESSAGE}

    # 2. Wrong password on INACTIVE account still returns 401 (does not leak status).
    wrong_pw_inactive = test_client.post(
        "/auth/login",
        json={"staff_id": inactive_id, "password": "WrongPassword#1", "role_code": "CASHIER"},
    )
    assert wrong_pw_inactive.status_code == 401
    assert wrong_pw_inactive.json() == {"detail": INVALID_CREDENTIALS_MESSAGE}

    # 3. INACTIVE and SUSPENDED accounts return 403.
    inactive_resp = test_client.post(
        "/auth/login",
        json={"staff_id": inactive_id, "password": password, "role_code": "CASHIER"},
    )
    assert inactive_resp.status_code == 403
    assert inactive_resp.json() == {"detail": INACTIVE_ACCOUNT_MESSAGE}

    suspended_resp = test_client.post(
        "/auth/login",
        json={"staff_id": suspended_id, "password": password, "role_code": "BRANCH_MANAGER"},
    )
    assert suspended_resp.status_code == 403
    assert suspended_resp.json() == {"detail": SUSPENDED_ACCOUNT_MESSAGE}

    # 4. Role mismatch returns 403.
    mismatch_resp = test_client.post(
        "/auth/login",
        json={"staff_id": active_id, "password": password, "role_code": "ADMIN"},
    )
    assert mismatch_resp.status_code == 403
    assert mismatch_resp.json() == {"detail": ROLE_MISMATCH_MESSAGE}

    # 5. Deactivated branch and missing branch on operational roles return 403.
    deact_resp = test_client.post(
        "/auth/login",
        json={
            "staff_id": deact_branch_id,
            "password": password,
            "role_code": "INVENTORY_MANAGER",
        },
    )
    assert deact_resp.status_code == 403
    assert deact_resp.json() == {"detail": DEACTIVATED_BRANCH_MESSAGE}

    missing_br_resp = test_client.post(
        "/auth/login",
        json={"staff_id": unassigned_id, "password": password, "role_code": "CASHIER"},
    )
    assert missing_br_resp.status_code == 403
    assert missing_br_resp.json() == {"detail": MISSING_BRANCH_ASSIGNMENT_MESSAGE}

    # 6. Removing the mandatory DASHBOARD_CASHIER_VIEW permission blocks login with 403.
    with TestingSessionLocal() as session:
        cashier_role = session.scalar(select(Role).where(Role.code == "CASHIER"))
        cashier_dash_perm = session.scalar(
            select(Permission).where(Permission.code == "DASHBOARD_CASHIER_VIEW")
        )
        assert cashier_role is not None and cashier_dash_perm is not None
        mapping = session.get(RolePermission, (cashier_dash_perm.id, cashier_role.id))
        assert mapping is not None
        session.delete(mapping)
        session.commit()

    no_dash_perm_resp = test_client.post(
        "/auth/login",
        json={"staff_id": active_id, "password": password, "role_code": "CASHIER"},
    )
    assert no_dash_perm_resp.status_code == 403
    assert no_dash_perm_resp.json() == {"detail": MISSING_DASHBOARD_PERMISSION_MESSAGE}

    # Verify zero user_sessions rows were persisted across all rejected login attempts.
    with TestingSessionLocal() as verify_db:
        total_sessions = verify_db.scalar(select(func.count(UserSession.id)))
        assert total_sessions == 0


def test_auth_endpoints_enforce_validation_missing_bearer_and_db_outage_safety(
    test_client: TestClient,
) -> None:
    """Input validation (422), missing Bearer headers (401), and DB outages (503) must respond safely."""
    bad_payload = test_client.post(
        "/auth/login",
        json={"staff_id": "BAD-ID", "password": "secret", "role_code": "ADMIN"},
    )
    assert bad_payload.status_code == 422

    me_without_token = test_client.get("/auth/me")
    assert me_without_token.status_code == 401
    assert me_without_token.json() == {"detail": AUTH_REQUIRED_MESSAGE}

    logout_without_token = test_client.post("/auth/logout")
    assert logout_without_token.status_code == 401
    assert logout_without_token.json() == {"detail": AUTH_REQUIRED_MESSAGE}

    # Simulate PostgreSQL outage during POST /auth/login and verify safe 503 message.
    previous_override = app.dependency_overrides.get(get_db)

    def _override_broken_db():
        yield _DisconnectedSession()

    app.dependency_overrides[get_db] = _override_broken_db
    try:
        with TestClient(app) as outage_client:
            outage_resp = outage_client.post(
                "/auth/login",
                json={
                    "staff_id": "EMP-00001",
                    "password": "AnyPassword#1",
                    "role_code": "ADMIN",
                },
            )
    finally:
        if previous_override is not None:
            app.dependency_overrides[get_db] = previous_override
        else:
            app.dependency_overrides.pop(get_db, None)

    assert outage_resp.status_code == 503
    assert outage_resp.json() == {
        "detail": "Unable to complete sign-in because the database is unavailable."
    }
    assert "postgresql" not in str(outage_resp.json()).lower()
