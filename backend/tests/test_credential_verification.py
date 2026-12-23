"""Automated integration tests for Functions 04 & 05 — POST /auth/verify-credentials."""

from __future__ import annotations

from collections.abc import Generator

import pytest
from fastapi import HTTPException
from fastapi.testclient import TestClient
from sqlalchemy import select, text
from sqlalchemy.exc import OperationalError
from sqlalchemy.orm import Session

from app.auth_routes import (
    INACTIVE_ACCOUNT_MESSAGE,
    INVALID_CREDENTIALS_MESSAGE,
    SUSPENDED_ACCOUNT_MESSAGE,
    is_account_active,
    verify_account_status,
)
from app.database import get_db
from app.db.seed_roles import seed_roles
from app.db.seed_temp_staff import seed_temp_staff
from app.db.session import create_db_engine, create_session_factory
from app.main import app
from app.models.auth import UserAccount, UserStatus

test_engine = create_db_engine("test")
TestingSessionLocal = create_session_factory("test")

_TEST_PASSWORDS = {
    "EMP-00001": "AdminTemp#01",
    "EMP-00002": "ManagerTemp#02",
    "EMP-00003": "CashierTemp#03",
    "EMP-00004": "InventoryTemp#04",
    "EMP-00005": "InactiveCashierTemp#05",
}


def _override_test_get_db() -> Generator[Session, None, None]:
    """Yield a session connected to `govipos_test` (`TEST_DATABASE_URL`)."""
    db = TestingSessionLocal()
    try:
        yield db
    finally:
        db.close()


class _DisconnectedSession:
    """Stub database session simulating a PostgreSQL outage during credential lookup."""

    def scalar(self, *_args, **_kwargs):
        raise OperationalError(
            statement="SELECT user_accounts.id FROM user_accounts WHERE staff_id = :staff_id",
            params={},
            orig=OSError("Simulated PostgreSQL connection failure"),
        )


@pytest.fixture(autouse=True)
def reset_and_seed_auth_tables():
    """Seed roles and temporary staff accounts cleanly in govipos_test around each test."""
    with test_engine.begin() as conn:
        conn.execute(text("TRUNCATE TABLE user_roles, user_accounts, roles RESTART IDENTITY CASCADE"))
    with TestingSessionLocal() as session:
        seed_roles(session)
        seed_temp_staff(session, passwords=_TEST_PASSWORDS, app_env="test")
    yield
    with test_engine.begin() as conn:
        conn.execute(text("TRUNCATE TABLE user_roles, user_accounts, roles RESTART IDENTITY CASCADE"))


@pytest.fixture()
def test_client() -> Generator[TestClient, None, None]:
    """Provide a FastAPI TestClient wired to `govipos_test` and restore overrides afterwards."""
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


def test_verify_credentials_succeeds_for_valid_staff_id_and_password(
    test_client: TestClient,
) -> None:
    """Valid Staff ID, matching password, and ACTIVE status should return HTTP 200."""
    response = test_client.post(
        "/auth/verify-credentials",
        json={"staff_id": "EMP-00001", "password": _TEST_PASSWORDS["EMP-00001"]},
    )

    assert response.status_code == 200
    assert response.json() == {
        "verified": True,
        "staff_id": "EMP-00001",
        "full_name": "Temp Admin User",
        "account_status": "ACTIVE",
        "message": "Staff ID, password, and active account status verified.",
    }


def test_verify_credentials_normalizes_lowercase_and_padded_staff_id(
    test_client: TestClient,
) -> None:
    """Lowercase and surrounding whitespace in Staff ID should normalize before DB lookup."""
    response = test_client.post(
        "/auth/verify-credentials",
        json={"staff_id": "  emp-00003  ", "password": _TEST_PASSWORDS["EMP-00003"]},
    )

    assert response.status_code == 200
    body = response.json()
    assert body["verified"] is True
    assert body["staff_id"] == "EMP-00003"
    assert body["account_status"] == "ACTIVE"


def test_verify_credentials_returns_generic_401_for_wrong_password(
    test_client: TestClient,
) -> None:
    """Wrong password for an existing Staff ID should return generic HTTP 401 message."""
    response = test_client.post(
        "/auth/verify-credentials",
        json={"staff_id": "EMP-00001", "password": "WrongPassword!"},
    )

    assert response.status_code == 401
    assert response.json() == {"detail": INVALID_CREDENTIALS_MESSAGE}


def test_verify_credentials_returns_identical_generic_401_for_unknown_staff_id(
    test_client: TestClient,
) -> None:
    """Unknown Staff ID should return the exact same generic HTTP 401 message as wrong password."""
    response = test_client.post(
        "/auth/verify-credentials",
        json={"staff_id": "EMP-99999", "password": "SomePassword123"},
    )

    assert response.status_code == 401
    assert response.json() == {"detail": INVALID_CREDENTIALS_MESSAGE}


def test_verify_credentials_rejects_invalid_staff_id_format_or_empty_password(
    test_client: TestClient,
) -> None:
    """Reused Pydantic validation should reject invalid Staff ID format and empty password with 422."""
    bad_format = test_client.post(
        "/auth/verify-credentials",
        json={"staff_id": "USR-00001", "password": "AnyPassword"},
    )
    assert bad_format.status_code == 422

    empty_password = test_client.post(
        "/auth/verify-credentials",
        json={"staff_id": "EMP-00001", "password": ""},
    )
    assert empty_password.status_code == 422


def test_verify_credentials_returns_503_when_database_unavailable() -> None:
    """Database failures should return HTTP 503 with a safe message and no leaked secrets."""
    previous_override = app.dependency_overrides.get(get_db)

    def _override_broken_db():
        yield _DisconnectedSession()

    app.dependency_overrides[get_db] = _override_broken_db
    try:
        with TestClient(app) as client:
            response = client.post(
                "/auth/verify-credentials",
                json={"staff_id": "EMP-00001", "password": "AnyPassword"},
            )
    finally:
        if previous_override is not None:
            app.dependency_overrides[get_db] = previous_override
        else:
            app.dependency_overrides.pop(get_db, None)

    assert response.status_code == 503
    body = response.json()
    assert body == {
        "detail": "Unable to verify credentials because the database is unavailable."
    }
    assert "postgresql" not in str(body).lower()


# --- Function 05: Account Status Verification Tests ---


def test_verify_credentials_rejects_inactive_account_with_403(
    test_client: TestClient,
) -> None:
    """Valid password for an INACTIVE temporary staff account must be rejected with HTTP 403."""
    response = test_client.post(
        "/auth/verify-credentials",
        json={"staff_id": "EMP-00005", "password": _TEST_PASSWORDS["EMP-00005"]},
    )

    assert response.status_code == 403
    assert response.json() == {"detail": INACTIVE_ACCOUNT_MESSAGE}


def test_verify_credentials_rejects_suspended_account_with_403(
    test_client: TestClient,
) -> None:
    """Valid password for a SUSPENDED staff account must be rejected with HTTP 403."""
    # Simulate a future Admin Dashboard action suspending an existing staff account.
    with TestingSessionLocal() as session:
        account = session.scalar(
            select(UserAccount).where(UserAccount.staff_id == "EMP-00002")
        )
        assert account is not None
        account.status = UserStatus.SUSPENDED
        session.commit()

    response = test_client.post(
        "/auth/verify-credentials",
        json={"staff_id": "EMP-00002", "password": _TEST_PASSWORDS["EMP-00002"]},
    )

    assert response.status_code == 403
    assert response.json() == {"detail": SUSPENDED_ACCOUNT_MESSAGE}


def test_verify_credentials_checks_password_before_account_status(
    test_client: TestClient,
) -> None:
    """Wrong password on an INACTIVE account must still return HTTP 401 so status is not leaked."""
    response = test_client.post(
        "/auth/verify-credentials",
        json={"staff_id": "EMP-00005", "password": "WrongPassword!"},
    )

    assert response.status_code == 401
    assert response.json() == {"detail": INVALID_CREDENTIALS_MESSAGE}


def test_reusable_account_status_helpers_support_future_admin_status_changes() -> None:
    """Reusable helpers should enforce user_accounts.status transitions (ACTIVE/INACTIVE/SUSPENDED)."""
    account = UserAccount(
        staff_id="EMP-00099",
        full_name="Status Test User",
        password_hash="dummy",
        status=UserStatus.ACTIVE,
    )
    assert is_account_active(account) is True
    assert verify_account_status(account) is account

    # Deactivating the account immediately causes verify_account_status to raise 403.
    account.status = UserStatus.INACTIVE
    assert is_account_active(account) is False
    with pytest.raises(HTTPException) as inactive_exc:
        verify_account_status(account)
    assert inactive_exc.value.status_code == 403
    assert inactive_exc.value.detail == INACTIVE_ACCOUNT_MESSAGE

    # Suspending the account also causes verify_account_status to raise 403.
    account.status = UserStatus.SUSPENDED
    assert is_account_active(account) is False
    with pytest.raises(HTTPException) as suspended_exc:
        verify_account_status(account)
    assert suspended_exc.value.status_code == 403
    assert suspended_exc.value.detail == SUSPENDED_ACCOUNT_MESSAGE
