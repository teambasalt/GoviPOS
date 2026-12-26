"""Automated tests for Phase 02 Subtask 2.1 — schema constraints, sequence, and user_sessions."""

from __future__ import annotations

from datetime import datetime, timedelta, timezone

import pytest
from sqlalchemy import inspect, select, text
from sqlalchemy.exc import IntegrityError

from app.core.security import hash_password
from app.db.base import Base
from app.db.seed_roles import seed_roles
from app.db.session import create_db_engine, create_session_factory
from app.models.auth import Role, UserAccount, UserRole, UserSession, UserStatus

# Connect strictly to the isolated test database (govipos_test), never the dev database.
test_engine = create_db_engine("test")
TestingSessionLocal = create_session_factory("test")


@pytest.fixture(autouse=True)
def reset_auth_schema_tables():
    """Prepare clean auth tables, reset staff_id_seq to 1, and seed the 4 default roles before each test."""
    Base.metadata.create_all(bind=test_engine)
    with test_engine.begin() as conn:
        conn.execute(
            text("TRUNCATE TABLE user_sessions, user_roles, user_accounts, roles RESTART IDENTITY CASCADE")
        )
        # Reset the Staff ID counter so every test starts cleanly from EMP-00001.
        conn.execute(text("SELECT setval('staff_id_seq', 1, false)"))
    with TestingSessionLocal() as session:
        seed_roles(session)
    yield
    # Clean up test records after the test finishes.
    with test_engine.begin() as conn:
        conn.execute(
            text("TRUNCATE TABLE user_sessions, user_roles, user_accounts, roles RESTART IDENTITY CASCADE")
        )
        conn.execute(text("SELECT setval('staff_id_seq', 1, false)"))


def test_user_sessions_table_and_expected_indexes_exist() -> None:
    """Check that PostgreSQL has the user_sessions table with all required columns and unique token index."""
    with test_engine.connect() as conn:
        inspector = inspect(conn)
        assert "user_sessions" in inspector.get_table_names()

        # Confirm all session tracking columns exist.
        columns = {col["name"] for col in inspector.get_columns("user_sessions")}
        assert {
            "id",
            "token_hash",
            "user_id",
            "role_id",
            "branch_id",
            "is_active",
            "created_at",
            "last_activity_at",
            "expires_at",
            "revoked_at",
            "revoked_reason",
        }.issubset(columns)

        # Confirm token_hash has a unique index for fast and safe token lookups.
        indexes = {idx["name"]: idx for idx in inspector.get_indexes("user_sessions")}
        assert "ix_user_sessions_token_hash" in indexes
        assert indexes["ix_user_sessions_token_hash"]["unique"] is True


def test_staff_id_seq_generates_sequential_numbers_for_emp_format() -> None:
    """Check that staff_id_seq counts up one by one so we can format EMP-00001, EMP-00002, etc."""
    with test_engine.connect() as conn:
        first_num = conn.execute(text("SELECT nextval('staff_id_seq')")).scalar_one()
        second_num = conn.execute(text("SELECT nextval('staff_id_seq')")).scalar_one()

    assert f"EMP-{first_num:05d}" == "EMP-00001"
    assert f"EMP-{second_num:05d}" == "EMP-00002"


def test_case_insensitive_email_index_blocks_duplicates_and_allows_nulls() -> None:
    """ix_user_accounts_email_lower must reject mixed-case duplicate emails while allowing NULL emails."""
    pw_hash = hash_password("StrongPass#123")

    # Two accounts with NULL email must succeed (compatible with temporary dev/test staff accounts).
    with TestingSessionLocal() as session:
        session.add_all(
            [
                UserAccount(staff_id="EMP-00001", full_name="Temp One", email=None, password_hash=pw_hash),
                UserAccount(staff_id="EMP-00002", full_name="Temp Two", email=None, password_hash=pw_hash),
                UserAccount(
                    staff_id="EMP-00003",
                    full_name="Sahan Perera",
                    email="Sahan.Perera@GoviPOS.lk",
                    password_hash=pw_hash,
                ),
            ]
        )
        session.commit()

    # Inserting the same email in lowercase must fail with IntegrityError.
    with TestingSessionLocal() as session:
        session.add(
            UserAccount(
                staff_id="EMP-00004",
                full_name="Duplicate Email Staff",
                email="sahan.perera@govipos.lk",
                password_hash=pw_hash,
            )
        )
        with pytest.raises(IntegrityError):
            session.commit()
        session.rollback()


def test_single_active_role_constraint_and_preserved_role_history() -> None:
    """Each staff member can hold only one active role at a time, while revoked history rows are preserved."""
    pw_hash = hash_password("StrongPass#123")

    with TestingSessionLocal() as session:
        cashier_role = session.scalar(select(Role).where(Role.code == "CASHIER"))
        inventory_role = session.scalar(select(Role).where(Role.code == "INVENTORY_MANAGER"))
        assert cashier_role is not None and inventory_role is not None

        # Create a sample staff account and give them the Cashier role first.
        user = UserAccount(
            staff_id="EMP-00010",
            full_name="Nimal Silva",
            email="nimal@govipos.lk",
            password_hash=pw_hash,
            status=UserStatus.ACTIVE,
        )
        session.add(user)
        session.flush()

        first_assignment = UserRole(user_id=user.id, role_id=cashier_role.id, is_active=True)
        session.add(first_assignment)
        session.commit()

        # Trying to add a second active role while Cashier is still active must be blocked by the DB.
        session.add(UserRole(user_id=user.id, role_id=inventory_role.id, is_active=True))
        with pytest.raises(IntegrityError):
            session.commit()
        session.rollback()

        # Trying to turn off a role without recording when it was revoked (revoked_at) must also fail.
        active_row = session.scalar(
            select(UserRole).where(UserRole.user_id == user.id, UserRole.is_active.is_(True))
        )
        assert active_row is not None
        active_row.is_active = False
        active_row.revoked_at = None
        with pytest.raises(IntegrityError):
            session.commit()
        session.rollback()

        # Properly deactivate the old Cashier role (with a revoked_at timestamp) and assign Inventory Manager.
        active_row = session.scalar(
            select(UserRole).where(UserRole.user_id == user.id, UserRole.is_active.is_(True))
        )
        assert active_row is not None
        active_row.is_active = False
        active_row.revoked_at = datetime.now(timezone.utc)
        session.flush()

        new_assignment = UserRole(user_id=user.id, role_id=inventory_role.id, is_active=True)
        session.add(new_assignment)
        session.commit()

        # Both the old deactivated role and the new active role must remain saved in history.
        all_history = session.scalars(
            select(UserRole).where(UserRole.user_id == user.id).order_by(UserRole.id)
        ).all()
        assert len(all_history) == 2
        assert all_history[0].role_id == cashier_role.id
        assert all_history[0].is_active is False
        assert all_history[0].revoked_at is not None
        assert all_history[1].role_id == inventory_role.id
        assert all_history[1].is_active is True
        assert all_history[1].revoked_at is None


def test_user_sessions_enforces_unique_token_hash_and_revocation_consistency() -> None:
    """user_sessions must enforce unique token hashes, active/revoked check state, and cascade delete."""
    pw_hash = hash_password("StrongPass#123")
    now = datetime.now(timezone.utc)

    with TestingSessionLocal() as session:
        admin_role = session.scalar(select(Role).where(Role.code == "ADMIN"))
        assert admin_role is not None

        user = UserAccount(
            staff_id="EMP-00011",
            full_name="Admin Session Test",
            email="session.admin@govipos.lk",
            password_hash=pw_hash,
        )
        session.add(user)
        session.flush()

        token_hash = "a" * 64
        user_session = UserSession(
            token_hash=token_hash,
            user_id=user.id,
            role_id=admin_role.id,
            branch_id=None,
            is_active=True,
            expires_at=now + timedelta(hours=8),
        )
        session.add(user_session)
        session.commit()

        # Duplicate token_hash must fail.
        session.add(
            UserSession(
                token_hash=token_hash,
                user_id=user.id,
                role_id=admin_role.id,
                is_active=True,
                expires_at=now + timedelta(hours=8),
            )
        )
        with pytest.raises(IntegrityError):
            session.commit()
        session.rollback()

        # Marking session inactive without revoked_at must fail check constraint.
        saved_session = session.scalar(select(UserSession).where(UserSession.token_hash == token_hash))
        assert saved_session is not None
        saved_session.is_active = False
        saved_session.revoked_at = None
        with pytest.raises(IntegrityError):
            session.commit()
        session.rollback()

        # Valid server-side revocation succeeds cleanly.
        saved_session = session.scalar(select(UserSession).where(UserSession.token_hash == token_hash))
        assert saved_session is not None
        saved_session.is_active = False
        saved_session.revoked_at = now
        saved_session.revoked_reason = "LOGOUT"
        session.commit()

        # Deleting the user cascades to user_sessions.
        db_user = session.get(UserAccount, user.id)
        assert db_user is not None
        session.delete(db_user)
        session.commit()
        assert session.scalar(select(UserSession).where(UserSession.token_hash == token_hash)) is None
