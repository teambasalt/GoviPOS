"""Automated tests for Phase 02 Subtask 2.4 — Initial Real Admin Bootstrap Seeder (seed_admin.py)."""

from __future__ import annotations

from fastapi.testclient import TestClient
import pytest
from sqlalchemy import func, select, text

from app.core.security import hash_password, verify_password
from app.database import get_db
from app.db import seed_admin as seed_admin_module
from app.db.base import Base
from app.db.seed_admin import (
    main as seed_admin_cli_main,
    seed_initial_admin,
)
from app.db.seed_branches import seed_branches
from app.db.seed_roles import seed_roles
from app.db.seed_temp_staff import seed_temp_staff
from app.db.session import create_db_engine, create_session_factory
from app.db.staff_integrity import DuplicateStaffError, StaffValidationError, assign_single_active_role
from app.main import app
from app.models.auth import UserAccount, UserRole, UserStatus
from app.models.branch import Branch, BranchStatus

test_engine = create_db_engine("test")
TestingSessionLocal = create_session_factory("test")

_TEMP_PASSWORDS = {
    "EMP-00001": "AdminTemp#01",
    "EMP-00002": "ManagerTemp#02",
    "EMP-00003": "CashierTemp#03",
    "EMP-00004": "InventoryTemp#04",
    "EMP-00005": "InactiveCashierTemp#05",
}


def _override_test_get_db():
    db = TestingSessionLocal()
    try:
        yield db
    finally:
        db.close()


@pytest.fixture(autouse=True)
def reset_admin_seed_tables():
    """Reset auth and branch tables cleanly in govipos_test around each test."""
    Base.metadata.create_all(bind=test_engine)
    with test_engine.begin() as conn:
        conn.execute(
            text(
                "TRUNCATE TABLE user_sessions, user_roles, user_accounts, "
                "role_permissions, permissions, branches, roles RESTART IDENTITY CASCADE"
            )
        )
        conn.execute(text("SELECT setval('staff_id_seq', 1, false)"))
    yield
    with test_engine.begin() as conn:
        conn.execute(
            text(
                "TRUNCATE TABLE user_sessions, user_roles, user_accounts, "
                "role_permissions, permissions, branches, roles RESTART IDENTITY CASCADE"
            )
        )
        conn.execute(text("SELECT setval('staff_id_seq', 1, false)"))


def test_seed_initial_admin_creates_hashed_admin_with_auto_staff_id_and_verifies_login() -> None:
    """Empty DB should bootstrap EMP-00001 with Argon2id hash, ADMIN role, and valid login check."""
    secret_pw = "RealGoviAdmin#2026"

    with TestingSessionLocal() as session:
        result = seed_initial_admin(
            session,
            full_name="  Kasun   Wickramasinghe  ",
            email="  Admin@GoviPOS.lk ",
            password=secret_pw,
        )

        assert result.created is True
        assert result.skipped is False
        assert result.staff_id == "EMP-00001"
        assert result.email == "admin@govipos.lk"
        assert result.role_code == "ADMIN"

        account = session.scalar(
            select(UserAccount).where(UserAccount.staff_id == "EMP-00001")
        )
        assert account is not None
        assert account.full_name == "Kasun Wickramasinghe"
        assert account.email == "admin@govipos.lk"
        assert account.status == UserStatus.ACTIVE
        assert account.branch_id is None
        assert account.password_hash != secret_pw
        assert account.password_hash.startswith("$argon2id$")
        assert verify_password(secret_pw, account.password_hash) is True

        active_roles = session.scalars(
            select(UserRole).where(
                UserRole.user_id == account.id,
                UserRole.is_active.is_(True),
            )
        ).all()
        assert len(active_roles) == 1

    # Confirm the bootstrapped real Admin passes existing POST /auth/verify-credentials.
    prev_override = app.dependency_overrides.get(get_db)
    app.dependency_overrides[get_db] = _override_test_get_db
    try:
        with TestClient(app) as client:
            resp = client.post(
                "/auth/verify-credentials",
                json={
                    "staff_id": "EMP-00001",
                    "password": secret_pw,
                    "role_code": "ADMIN",
                },
            )
            assert resp.status_code == 200
            assert resp.json()["verified"] is True
            assert resp.json()["role_code"] == "ADMIN"
    finally:
        if prev_override is not None:
            app.dependency_overrides[get_db] = prev_override
        else:
            app.dependency_overrides.pop(get_db, None)


def test_seed_initial_admin_ignores_temp_admin_and_generates_emp_00006() -> None:
    """Having Temp Admin User (EMP-00001..00005) must not block real Admin creation (EMP-00006)."""
    with TestingSessionLocal() as session:
        seed_roles(session)
        seed_temp_staff(session, passwords=_TEMP_PASSWORDS, app_env="test")

        result = seed_initial_admin(
            session,
            full_name="Permanent System Admin",
            email="real.admin@govipos.lk",
            password="RealGoviAdmin#2026",
        )
        total_users = session.scalar(select(func.count(UserAccount.id)))

    assert result.created is True
    assert result.staff_id == "EMP-00006"
    assert total_users == 6


def test_seed_initial_admin_is_idempotent_and_preserves_existing_real_admin() -> None:
    """Once a real active Admin exists, repeat runs must skip without overwriting their data."""
    with TestingSessionLocal() as session:
        first = seed_initial_admin(
            session,
            full_name="Primary Admin",
            email="primary.admin@govipos.lk",
            password="PrimaryAdmin#2026",
        )
        second = seed_initial_admin(
            session,
            full_name="Different Admin Name",
            email="second.admin@govipos.lk",
            password="DifferentPassword#99",
        )

        saved = session.scalar(
            select(UserAccount).where(UserAccount.staff_id == first.staff_id)
        )
        total_users = session.scalar(select(func.count(UserAccount.id)))

    assert first.created is True
    assert second.created is False
    assert second.skipped is True
    assert second.staff_id == first.staff_id
    assert second.reason == "active_admin_present"
    assert total_users == 1
    assert saved is not None
    assert saved.full_name == "Primary Admin"
    assert saved.email == "primary.admin@govipos.lk"
    assert verify_password("PrimaryAdmin#2026", saved.password_hash) is True


def test_seed_initial_admin_supports_optional_active_branch_and_rejects_deactivated_branch() -> None:
    """Optional INITIAL_ADMIN_BRANCH_CODE links active branches and rejects missing/deactivated ones."""
    with TestingSessionLocal() as session:
        seed_branches(session)
        deactivated = session.scalar(
            select(Branch).where(Branch.branch_code == "BR-BAD-05")
        )
        assert deactivated is not None
        deactivated.status = BranchStatus.DEACTIVATED
        session.commit()

        with pytest.raises(StaffValidationError, match="deactivated"):
            seed_initial_admin(
                session,
                full_name="Branch Scoped Admin",
                email="hq.admin@govipos.lk",
                password="RealGoviAdmin#2026",
                branch_code="BR-BAD-05",
            )

        with pytest.raises(StaffValidationError, match="does not exist"):
            seed_initial_admin(
                session,
                full_name="Branch Scoped Admin",
                email="hq.admin@govipos.lk",
                password="RealGoviAdmin#2026",
                branch_code="BR-NONE-99",
            )

        result = seed_initial_admin(
            session,
            full_name="Branch Scoped Admin",
            email="hq.admin@govipos.lk",
            password="RealGoviAdmin#2026",
            branch_code="br-pil-01",
        )
        account = session.scalar(
            select(UserAccount).where(UserAccount.staff_id == result.staff_id)
        )
        pil_branch = session.scalar(
            select(Branch).where(Branch.branch_code == "BR-PIL-01")
        )

    assert result.created is True
    assert account is not None and pil_branch is not None
    assert account.branch_id == pil_branch.id


def test_seed_initial_admin_rejects_placeholder_weak_temp_prefix_or_duplicate_email() -> None:
    """Invalid names, placeholder/weak passwords, or email conflicts with non-Admin staff must fail."""
    with TestingSessionLocal() as session:
        seed_roles(session)
        pil_branch = Branch(
            branch_code="BR-PIL-01",
            branch_name="Piliyandala #01",
            province="Western",
            street_address="Horana Rd",
            phone="0112614400",
        )
        session.add(pil_branch)
        session.flush()

        # Pre-existing Cashier owning 'taken@govipos.lk'.
        cashier = UserAccount(
            staff_id="EMP-00001",
            full_name="Existing Cashier",
            email="taken@govipos.lk",
            branch_id=pil_branch.id,
            password_hash=hash_password("CashierPass#01"),
        )
        session.add(cashier)
        assign_single_active_role(
            session,
            account=cashier,
            role_code="CASHIER",
            branch_id=pil_branch.id,
        )
        session.commit()

        with pytest.raises(RuntimeError, match="INITIAL_ADMIN_PASSWORD"):
            seed_initial_admin(
                session,
                full_name="Real Admin",
                email="admin@govipos.lk",
                password="replace_with_strong_initial_admin_password",
            )

        with pytest.raises(StaffValidationError, match="Temp "):
            seed_initial_admin(
                session,
                full_name="Temp Should Fail",
                email="admin@govipos.lk",
                password="RealGoviAdmin#2026",
            )

        with pytest.raises(StaffValidationError):
            seed_initial_admin(
                session,
                full_name="Real Admin",
                email="admin@govipos.lk",
                password="weak",
            )

        with pytest.raises(DuplicateStaffError):
            seed_initial_admin(
                session,
                full_name="Real Admin",
                email="TAKEN@govipos.lk",
                password="RealGoviAdmin#2026",
            )


def test_seed_initial_admin_rolls_back_atomically_on_role_assignment_failure(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    """If role assignment fails after flushing UserAccount, rollback must leave zero orphaned users."""
    def _simulated_role_failure(*_args, **_kwargs):
        raise RuntimeError("Simulated mid-transaction failure")

    monkeypatch.setattr(
        seed_admin_module,
        "assign_single_active_role",
        _simulated_role_failure,
    )

    with TestingSessionLocal() as session:
        with pytest.raises(RuntimeError, match="Simulated mid-transaction failure"):
            seed_initial_admin(
                session,
                full_name="Rollback Test Admin",
                email="rollback.admin@govipos.lk",
                password="RealGoviAdmin#2026",
            )

    with TestingSessionLocal() as verify_session:
        remaining = verify_session.scalar(
            select(UserAccount).where(UserAccount.email == "rollback.admin@govipos.lk")
        )
        assert remaining is None


def test_seed_admin_cli_creates_admin_from_env_without_printing_password(
    monkeypatch: pytest.MonkeyPatch,
    capsys: pytest.CaptureFixture[str],
) -> None:
    """CLI main(--target test) must read env vars, print generated Staff ID, and never leak secrets."""
    secret = "SuperSecret#Admin99"
    monkeypatch.setenv("INITIAL_ADMIN_FULL_NAME", "CLI Bootstrap Admin")
    monkeypatch.setenv("INITIAL_ADMIN_EMAIL", "cli.admin@govipos.lk")
    monkeypatch.setenv("INITIAL_ADMIN_PASSWORD", secret)
    monkeypatch.delenv("INITIAL_ADMIN_BRANCH_CODE", raising=False)

    exit_code = seed_admin_cli_main(["--target", "test"])
    captured = capsys.readouterr()

    assert exit_code == 0
    assert "[govipos_test] Initial Admin created: staff_id=EMP-00001" in captured.out
    assert secret not in captured.out
    assert secret not in captured.err
