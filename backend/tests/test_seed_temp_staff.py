"""Automated tests for duplicate-safe temporary dev/test staff seeding."""

from __future__ import annotations

import pytest
from sqlalchemy import select, text

from app.core.security import verify_password
from app.db.seed_roles import seed_roles
from app.db.seed_temp_staff import TEMP_STAFF_SPECS, seed_temp_staff
from app.db.session import create_db_engine, create_session_factory
from app.models.auth import Role, UserAccount, UserRole

test_engine = create_db_engine("test")
TestingSessionLocal = create_session_factory("test")

_TEST_PASSWORDS = {
    "EMP-00001": "AdminTemp#01",
    "EMP-00002": "ManagerTemp#02",
    "EMP-00003": "CashierTemp#03",
    "EMP-00004": "InventoryTemp#04",
}


@pytest.fixture(autouse=True)
def clean_auth_tables():
    """Reset user_roles, user_accounts, and roles around each test on govipos_test."""
    with test_engine.begin() as conn:
        conn.execute(text("TRUNCATE TABLE user_roles, user_accounts, roles RESTART IDENTITY CASCADE"))
    yield
    with test_engine.begin() as conn:
        conn.execute(text("TRUNCATE TABLE user_roles, user_accounts, roles RESTART IDENTITY CASCADE"))


def test_seed_temp_staff_creates_four_hashed_accounts_with_role_assignments() -> None:
    """Seeding should insert EMP-00001..EMP-00004 with Argon2id hashes and role assignments."""
    with TestingSessionLocal() as session:
        seed_roles(session)
        result = seed_temp_staff(session, passwords=_TEST_PASSWORDS, app_env="test")

        accounts = session.scalars(select(UserAccount).order_by(UserAccount.staff_id)).all()
        assignments = session.execute(
            select(UserAccount.staff_id, Role.code)
            .join(UserRole, UserRole.user_id == UserAccount.id)
            .join(Role, Role.id == UserRole.role_id)
            .where(UserRole.is_active.is_(True))
            .order_by(UserAccount.staff_id)
        ).all()

    assert result.accounts_inserted == 4
    assert result.accounts_skipped == 0
    assert result.roles_assigned == 4
    assert result.roles_skipped == 0

    assert [a.staff_id for a in accounts] == ["EMP-00001", "EMP-00002", "EMP-00003", "EMP-00004"]
    assert all(a.branch_id is None for a in accounts)

    for account in accounts:
        raw_pw = _TEST_PASSWORDS[account.staff_id]
        assert account.password_hash.startswith("$argon2id$")
        assert raw_pw not in account.password_hash
        assert verify_password(raw_pw, account.password_hash) is True

    assert [(staff_id, code) for staff_id, code in assignments] == [
        (spec.staff_id, spec.role_code) for spec in TEMP_STAFF_SPECS
    ]


def test_seed_temp_staff_is_duplicate_safe_on_repeat_runs() -> None:
    """Running seed_temp_staff twice must not duplicate accounts, role links, or alter hashes."""
    with TestingSessionLocal() as session:
        seed_roles(session)
        first = seed_temp_staff(session, passwords=_TEST_PASSWORDS, app_env="test")
        first_hashes = {
            a.staff_id: a.password_hash for a in session.scalars(select(UserAccount)).all()
        }

        second = seed_temp_staff(session, passwords=_TEST_PASSWORDS, app_env="test")
        second_hashes = {
            a.staff_id: a.password_hash for a in session.scalars(select(UserAccount)).all()
        }
        total_assignments = len(session.scalars(select(UserRole)).all())

    assert first.accounts_inserted == 4
    assert second.accounts_inserted == 0
    assert second.accounts_skipped == 4
    assert second.passwords_updated == 0
    assert second.roles_assigned == 0
    assert second.roles_skipped == 4
    assert total_assignments == 4
    assert second_hashes == first_hashes


def test_seed_temp_staff_syncs_password_hash_when_env_password_changes() -> None:
    """Changing a temporary password and re-seeding should update its hash without duplicating rows."""
    updated_passwords = {
        **_TEST_PASSWORDS,
        "EMP-00001": "NewAdminPass#99",
    }

    with TestingSessionLocal() as session:
        seed_roles(session)
        seed_temp_staff(session, passwords=_TEST_PASSWORDS, app_env="test")

        updated = seed_temp_staff(session, passwords=updated_passwords, app_env="test")
        accounts = {
            a.staff_id: a for a in session.scalars(select(UserAccount)).all()
        }
        total_assignments = len(session.scalars(select(UserRole)).all())

    assert updated.accounts_inserted == 0
    assert updated.accounts_skipped == 4
    assert updated.passwords_updated == 1
    assert len(accounts) == 4
    assert total_assignments == 4
    assert verify_password("NewAdminPass#99", accounts["EMP-00001"].password_hash) is True
    assert verify_password("AdminTemp#01", accounts["EMP-00001"].password_hash) is False


def test_seed_temp_staff_fails_when_required_roles_missing() -> None:
    """Seeder must not recreate roles; it should fail cleanly if roles are not seeded."""
    with TestingSessionLocal() as session:
        with pytest.raises(RuntimeError, match="Missing required roles in database"):
            seed_temp_staff(session, passwords=_TEST_PASSWORDS, app_env="test")

        assert session.scalars(select(UserAccount)).all() == []


def test_seed_temp_staff_blocks_production_environment() -> None:
    """Seeder must refuse to run when APP_ENV is production."""
    with TestingSessionLocal() as session:
        seed_roles(session)
        with pytest.raises(RuntimeError, match="disabled in production"):
            seed_temp_staff(session, passwords=_TEST_PASSWORDS, app_env="production")


def test_seed_temp_staff_rejects_missing_or_placeholder_passwords(monkeypatch: pytest.MonkeyPatch) -> None:
    """Seeder must refuse to run if temporary passwords are not configured in local .env."""
    monkeypatch.setenv("DEV_SEED_STAFF_PASSWORD", "replace_with_local_dev_seed_password")
    for spec in TEMP_STAFF_SPECS:
        monkeypatch.delenv(spec.password_env_var, raising=False)

    with TestingSessionLocal() as session:
        seed_roles(session)
        with pytest.raises(RuntimeError, match="Missing temporary seed password"):
            seed_temp_staff(session, app_env="test")
