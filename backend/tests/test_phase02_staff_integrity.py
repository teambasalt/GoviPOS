"""Automated unit and integration tests for Phase 02 Subtask 2.2 — staff_integrity helpers."""

from __future__ import annotations

import pytest
from sqlalchemy import select, text

from app.core.security import hash_password
from app.db.base import Base
from app.db.seed_roles import seed_roles
from app.db.seed_temp_staff import seed_temp_staff
from app.db.session import create_db_engine, create_session_factory
from app.db.staff_integrity import (
    DuplicateStaffError,
    StaffValidationError,
    assign_single_active_role,
    generate_next_staff_id,
    normalize_and_validate_email,
    sync_branch_manager_link,
    validate_branch_for_role,
    validate_password_strength,
)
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


@pytest.fixture(autouse=True)
def reset_staff_integrity_tables():
    """Reset auth and branch tables cleanly in govipos_test around each test."""
    Base.metadata.create_all(bind=test_engine)
    with test_engine.begin() as conn:
        conn.execute(
            text(
                "TRUNCATE TABLE user_sessions, user_roles, user_accounts, branches, roles "
                "RESTART IDENTITY CASCADE"
            )
        )
        conn.execute(text("SELECT setval('staff_id_seq', 1, false)"))
    with TestingSessionLocal() as session:
        seed_roles(session)
    yield
    with test_engine.begin() as conn:
        conn.execute(
            text(
                "TRUNCATE TABLE user_sessions, user_roles, user_accounts, branches, roles "
                "RESTART IDENTITY CASCADE"
            )
        )
        conn.execute(text("SELECT setval('staff_id_seq', 1, false)"))


def _create_branch(
    session,
    *,
    code: str = "BR-PIL-01",
    name: str = "Piliyandala #01",
    status: BranchStatus = BranchStatus.ACTIVE,
) -> Branch:
    branch = Branch(
        branch_code=code,
        branch_name=name,
        province="Western",
        street_address="No. 12, Horana Road, Piliyandala",
        phone="0112614400",
        status=status,
    )
    session.add(branch)
    session.flush()
    return branch


def test_generate_next_staff_id_starts_at_emp_00001_when_empty() -> None:
    """Empty user_accounts table should generate EMP-00001, EMP-00002 sequentially."""
    with TestingSessionLocal() as session:
        first_id = generate_next_staff_id(session)
        second_id = generate_next_staff_id(session)

    assert first_id == "EMP-00001"
    assert second_id == "EMP-00002"


def test_generate_next_staff_id_skips_past_existing_temp_staff_accounts() -> None:
    """When EMP-00001..EMP-00005 already exist, auto-generation must advance to EMP-00006."""
    with TestingSessionLocal() as session:
        seed_temp_staff(session, passwords=_TEMP_PASSWORDS, app_env="test")
        generated_id = generate_next_staff_id(session)

    assert generated_id == "EMP-00006"


def test_generate_next_staff_id_raises_when_max_capacity_reached() -> None:
    """Exhausting EMP-99999 must raise a clear StaffValidationError."""
    with test_engine.begin() as conn:
        conn.execute(text("SELECT setval('staff_id_seq', 99999, true)"))

    with TestingSessionLocal() as session:
        with pytest.raises(StaffValidationError, match="EMP-99999"):
            generate_next_staff_id(session)


def test_normalize_and_validate_email_enforces_format_and_case_insensitive_uniqueness() -> None:
    """Emails must normalize to lowercase, reject malformed inputs, and detect duplicates."""
    pw_hash = hash_password("StrongPass#01")

    with TestingSessionLocal() as session:
        cleaned = normalize_and_validate_email(session, "  Kasun.Perera@GoviPOS.lk  ")
        assert cleaned == "kasun.perera@govipos.lk"

        user = UserAccount(
            staff_id="EMP-00001",
            full_name="Kasun Perera",
            email=cleaned,
            password_hash=pw_hash,
        )
        session.add(user)
        session.commit()

        # Mixed-case duplicate email must raise DuplicateStaffError with field='email'.
        with pytest.raises(DuplicateStaffError) as dup_exc:
            normalize_and_validate_email(session, "KASUN.PERERA@govipos.lk")
        assert dup_exc.value.field == "email"

        # Excluding the user's own ID during profile updates must succeed.
        assert (
            normalize_and_validate_email(
                session,
                "Kasun.Perera@govipos.lk",
                exclude_user_id=user.id,
            )
            == "kasun.perera@govipos.lk"
        )

        for bad_email in ("", "   ", "not-an-email", ".leading@govipos.lk", "two..dots@govipos.lk"):
            with pytest.raises(StaffValidationError):
                normalize_and_validate_email(session, bad_email)


@pytest.mark.parametrize(
    "weak_password",
    [
        "",
        "Short#1",
        "nouppercase#1",
        "NOLOWERCASE#1",
        "NoDigitsHere#",
        "NoSpecialChar123",
        "Has Space#123",
    ],
)
def test_validate_password_strength_rejects_weak_passwords(weak_password: str) -> None:
    """Passwords missing length, case, digit, or symbol rules must fail validation."""
    with pytest.raises(StaffValidationError):
        validate_password_strength(weak_password)


def test_validate_password_strength_accepts_compliant_password() -> None:
    """Compliant passwords must be returned unmodified ready for Argon2id hashing."""
    assert validate_password_strength("GoviAdmin#2026") == "GoviAdmin#2026"


def test_validate_branch_for_role_enforces_active_branch_rules() -> None:
    """Operational roles require an ACTIVE branch; ADMIN allows None or an ACTIVE branch."""
    with TestingSessionLocal() as session:
        active_branch = _create_branch(session, code="BR-PIL-01", name="Piliyandala #01")
        deactivated_branch = _create_branch(
            session,
            code="BR-OLD-99",
            name="Closed Branch #99",
            status=BranchStatus.DEACTIVATED,
        )
        session.commit()

        # ADMIN may omit branch_id (Head Office / All Branches) or link an active branch.
        assert validate_branch_for_role(session, "ADMIN", None) is None
        assert validate_branch_for_role(session, "admin", active_branch.id) == active_branch

        # Operational roles must provide an active branch.
        for operational_role in ("CASHIER", "BRANCH_MANAGER", "INVENTORY_MANAGER"):
            with pytest.raises(StaffValidationError, match="active store branch"):
                validate_branch_for_role(session, operational_role, None)
            assert (
                validate_branch_for_role(session, operational_role, active_branch.id)
                == active_branch
            )

        # Deactivated or missing branches must be rejected for every role.
        with pytest.raises(StaffValidationError, match="deactivated"):
            validate_branch_for_role(session, "CASHIER", deactivated_branch.id)
        with pytest.raises(StaffValidationError, match="does not exist"):
            validate_branch_for_role(session, "CASHIER", 99999)


def test_assign_single_active_role_preserves_history_and_syncs_branch_manager() -> None:
    """Role changes must revoke old roles into history, keep 1 active role, and sync Branch.manager_id."""
    pw_hash = hash_password("StrongPass#01")

    with TestingSessionLocal() as session:
        branch_a = _create_branch(session, code="BR-PIL-01", name="Piliyandala #01")
        branch_b = _create_branch(session, code="BR-DAM-02", name="Dambulla #02")

        admin_actor = UserAccount(
            staff_id=generate_next_staff_id(session),
            full_name="System Admin",
            email="admin@govipos.lk",
            password_hash=pw_hash,
        )
        session.add(admin_actor)
        assign_single_active_role(session, account=admin_actor, role_code="ADMIN", branch_id=None)

        staff = UserAccount(
            staff_id=generate_next_staff_id(session),
            full_name="Roshan Jayawardena",
            email="roshan@govipos.lk",
            password_hash=pw_hash,
        )
        session.add(staff)

        # 1. Initial assignment: CASHIER at Branch A.
        first = assign_single_active_role(
            session,
            account=staff,
            role_code="CASHIER",
            branch_id=branch_a.id,
            assigned_by_user_id=admin_actor.id,
        )
        session.commit()
        assert first.is_active is True
        assert staff.branch_id == branch_a.id
        assert branch_a.manager_id is None

        # 2. Promote to BRANCH_MANAGER at Branch A -> revokes CASHIER, sets branch_a.manager_id.
        second = assign_single_active_role(
            session,
            account=staff,
            role_code="BRANCH_MANAGER",
            branch_id=branch_a.id,
            assigned_by_user_id=admin_actor.id,
        )
        session.commit()
        assert second.is_active is True
        assert branch_a.manager_id == staff.id

        # 3. Same role (BRANCH_MANAGER), transfer to Branch B -> updates branch in place & moves manager_id.
        same_role_transfer = assign_single_active_role(
            session,
            account=staff,
            role_code="BRANCH_MANAGER",
            branch_id=branch_b.id,
            assigned_by_user_id=admin_actor.id,
        )
        session.commit()
        assert same_role_transfer.id == second.id
        assert branch_a.manager_id is None
        assert branch_b.manager_id == staff.id
        assert staff.branch_id == branch_b.id

        # 4. Reassign to INVENTORY_MANAGER at Branch B -> revokes BRANCH_MANAGER & clears branch_b.manager_id.
        third = assign_single_active_role(
            session,
            account=staff,
            role_code="INVENTORY_MANAGER",
            branch_id=branch_b.id,
            assigned_by_user_id=admin_actor.id,
        )
        session.commit()
        assert third.is_active is True
        assert branch_b.manager_id is None

        # Verify complete role history: 2 revoked historical records + 1 active record.
        history = session.scalars(
            select(UserRole).where(UserRole.user_id == staff.id).order_by(UserRole.id)
        ).all()
        assert len(history) == 3
        assert [row.is_active for row in history] == [False, False, True]
        assert history[0].revoked_at is not None
        assert history[1].revoked_at is not None
        assert history[2].revoked_at is None
        assert all(row.assigned_by == admin_actor.id for row in history)

        # Deactivating a Branch Manager also clears Branch.manager_id cleanly via sync_branch_manager_link.
        assign_single_active_role(
            session,
            account=staff,
            role_code="BRANCH_MANAGER",
            branch_id=branch_a.id,
            assigned_by_user_id=admin_actor.id,
        )
        session.commit()
        assert branch_a.manager_id == staff.id

        staff.status = UserStatus.INACTIVE
        sync_branch_manager_link(
            session,
            account=staff,
            active_role_code="BRANCH_MANAGER",
            target_branch=branch_a,
        )
        session.commit()
        assert branch_a.manager_id is None
