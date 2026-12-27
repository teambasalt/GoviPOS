"""Automated tests for Phase 03 Subtask 3.1 — validation unification and server-side session core."""

from __future__ import annotations

from datetime import datetime, timedelta, timezone

import pytest
from sqlalchemy import select, text

from app.core.config import DEFAULT_SESSION_TTL_MINUTES, get_session_ttl_minutes
from app.core.security import hash_password
from app.core.sessions import (
    SessionRevokeReason,
    create_user_session,
    find_session_by_token,
    generate_session_token,
    hash_session_token,
    is_session_expired,
    revoke_session,
    revoke_session_by_token,
    revoke_user_sessions,
    touch_session_activity,
)
from app.db.base import Base
from app.db.seed_branches import seed_branches
from app.db.seed_roles import seed_roles
from app.db.session import create_db_engine, create_session_factory
from app.db.staff_integrity import (
    StaffValidationError,
    assign_single_active_role,
    generate_next_staff_id,
    get_active_user_role,
    validate_staff_full_name,
)
from app.models.auth import Role, UserAccount, UserSession
from app.models.branch import Branch
from app.schemas import normalize_role_code_value

test_engine = create_db_engine("test")
TestingSessionLocal = create_session_factory("test")


@pytest.fixture(autouse=True)
def reset_session_test_tables():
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
        seed_branches(session)
    yield
    with test_engine.begin() as conn:
        conn.execute(
            text(
                "TRUNCATE TABLE user_sessions, user_roles, user_accounts, branches, roles "
                "RESTART IDENTITY CASCADE"
            )
        )
        conn.execute(text("SELECT setval('staff_id_seq', 1, false)"))


def _create_sample_cashier(session) -> tuple[UserAccount, Role, Branch]:
    branch = session.scalar(select(Branch).where(Branch.branch_code == "BR-PIL-01"))
    assert branch is not None

    user = UserAccount(
        staff_id=generate_next_staff_id(session),
        full_name="Priyantha Kumara",
        email="priyantha@govipos.lk",
        password_hash=hash_password("CashierPass#2026"),
    )
    session.add(user)
    assignment = assign_single_active_role(
        session,
        account=user,
        role_code="CASHIER",
        branch_id=branch.id,
    )
    role = session.get(Role, assignment.role_id)
    assert role is not None
    session.commit()
    return user, role, branch


def test_unified_role_and_full_name_validators_handle_valid_and_invalid_inputs() -> None:
    """Shared normalize_role_code_value and validate_staff_full_name must enforce canonical rules."""
    assert normalize_role_code_value("  branch_manager ") == "BRANCH_MANAGER"
    with pytest.raises(ValueError, match="Please select your assigned staff role"):
        normalize_role_code_value("   ")

    assert validate_staff_full_name("  Nimal   Perera  ") == "Nimal Perera"
    with pytest.raises(StaffValidationError, match="Temp "):
        validate_staff_full_name("Temp Fake User")
    with pytest.raises(StaffValidationError):
        validate_staff_full_name("A")


def test_get_session_ttl_minutes_reads_env_and_rejects_invalid_values(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    """SESSION_TTL_MINUTES should default to 480 and validate positive bounds when set."""
    monkeypatch.delenv("SESSION_TTL_MINUTES", raising=False)
    assert get_session_ttl_minutes() == DEFAULT_SESSION_TTL_MINUTES

    monkeypatch.setenv("SESSION_TTL_MINUTES", "120")
    assert get_session_ttl_minutes() == 120

    for bad_ttl in ("abc", "0", "-15", "999999"):
        monkeypatch.setenv("SESSION_TTL_MINUTES", bad_ttl)
        with pytest.raises(RuntimeError, match="SESSION_TTL_MINUTES"):
            get_session_ttl_minutes()


def test_token_generation_and_sha256_hashing_never_store_raw_token() -> None:
    """Generated tokens must be unique and hashed into deterministic 64-char SHA-256 digests."""
    token_a = generate_session_token()
    token_b = generate_session_token()
    assert token_a != token_b
    assert len(token_a) >= 40

    digest = hash_session_token(token_a)
    assert len(digest) == 64
    assert digest != token_a
    assert hash_session_token(f"  {token_a}  ") == digest

    with pytest.raises(ValueError):
        hash_session_token("   ")


def test_create_find_touch_expire_and_single_logout_revocation() -> None:
    """Session lifecycle helpers should persist hashed tokens, track activity, detect expiry, and revoke cleanly."""
    base_time = datetime(2026, 12, 27, 10, 0, tzinfo=timezone.utc)

    with TestingSessionLocal() as session:
        user, role, branch = _create_sample_cashier(session)
        active_role = get_active_user_role(session, user.id)
        assert active_role is not None and active_role.role_id == role.id

        raw_token, created = create_user_session(
            session,
            user_id=user.id,
            role_id=role.id,
            branch_id=branch.id,
            ttl_minutes=60,
            now=base_time,
        )
        session.commit()

        assert created.token_hash == hash_session_token(raw_token)
        assert created.token_hash != raw_token
        assert created.is_active is True
        assert created.expires_at == base_time + timedelta(minutes=60)

        found = find_session_by_token(session, raw_token)
        assert found is not None and found.id == created.id
        assert find_session_by_token(session, "unknown-token") is None
        assert find_session_by_token(session, "") is None

        # Expiration checks before and at/after expires_at.
        assert is_session_expired(found, now=base_time + timedelta(minutes=59)) is False
        assert is_session_expired(found, now=base_time + timedelta(minutes=60)) is True

        # Activity update advances last_activity_at.
        later = base_time + timedelta(minutes=15)
        touch_session_activity(session, found, now=later)
        session.commit()
        assert found.last_activity_at == later

        # First revocation marks session inactive with reason; second call preserves original timestamp/reason.
        logout_time = base_time + timedelta(minutes=20)
        assert (
            revoke_session_by_token(
                session,
                raw_token,
                reason=SessionRevokeReason.LOGOUT,
                now=logout_time,
            )
            is True
        )
        session.commit()

        assert found.is_active is False
        assert found.revoked_at == logout_time
        assert found.revoked_reason == "LOGOUT"

        assert (
            revoke_session(
                session,
                found,
                reason=SessionRevokeReason.EXPIRED,
                now=logout_time + timedelta(minutes=5),
            )
            is False
        )
        assert found.revoked_reason == "LOGOUT"
        assert found.revoked_at == logout_time


def test_revoke_user_sessions_invalidates_all_active_sessions_and_supports_exclusion() -> None:
    """Bulk session revocation must invalidate active sessions for role/status/password updates."""
    now = datetime(2026, 12, 27, 11, 0, tzinfo=timezone.utc)

    with TestingSessionLocal() as session:
        user, role, branch = _create_sample_cashier(session)

        _, s1 = create_user_session(
            session, user_id=user.id, role_id=role.id, branch_id=branch.id, now=now
        )
        _, s2 = create_user_session(
            session, user_id=user.id, role_id=role.id, branch_id=branch.id, now=now
        )
        _, s3 = create_user_session(
            session, user_id=user.id, role_id=role.id, branch_id=branch.id, now=now
        )
        # Pre-revoke s3 as a prior logout to verify its historical reason is preserved.
        revoke_session(session, s3, reason=SessionRevokeReason.LOGOUT, now=now)
        session.commit()

        # Exclude s1 (e.g., user changing their own password on terminal 1 -> revokes only s2).
        revoked_other = revoke_user_sessions(
            session,
            user.id,
            reason=SessionRevokeReason.PASSWORD_CHANGED,
            exclude_session_id=s1.id,
            now=now + timedelta(minutes=5),
        )
        session.commit()

        assert revoked_other == 1
        assert s1.is_active is True
        assert s2.is_active is False and s2.revoked_reason == "PASSWORD_CHANGED"
        assert s3.is_active is False and s3.revoked_reason == "LOGOUT"

        # Admin role change revokes all remaining active sessions (s1).
        revoked_all = revoke_user_sessions(
            session,
            user.id,
            reason=SessionRevokeReason.ROLE_CHANGED,
            now=now + timedelta(minutes=10),
        )
        session.commit()

        assert revoked_all == 1
        assert s1.is_active is False and s1.revoked_reason == "ROLE_CHANGED"
