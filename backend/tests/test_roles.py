"""Automated tests for idempotent role seeding and GET /auth/roles (Function 01)."""

from __future__ import annotations

from collections.abc import Generator

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import select, text
from sqlalchemy.exc import OperationalError
from sqlalchemy.orm import Session

from app.database import get_db
from app.db.seed_roles import DEFAULT_ROLES, seed_roles
from app.db.session import create_db_engine, create_session_factory
from app.main import app
from app.models.auth import Role

test_engine = create_db_engine("test")
TestingSessionLocal = create_session_factory("test")


def _override_test_get_db() -> Generator[Session, None, None]:
    """Yield a session connected to `govipos_test` (`TEST_DATABASE_URL`)."""
    db = TestingSessionLocal()
    try:
        yield db
    finally:
        db.close()


class _DisconnectedSession:
    """Stub database session simulating a PostgreSQL outage during role lookup."""

    def scalars(self, *_args, **_kwargs):
        raise OperationalError(
            statement="SELECT roles.id, roles.code, roles.name FROM roles",
            params={},
            orig=OSError("Simulated PostgreSQL connection failure"),
        )


@pytest.fixture(autouse=True)
def clean_roles_table():
    """Reset only the roles table around each test without altering Alembic-managed tables."""
    with test_engine.begin() as conn:
        conn.execute(text("TRUNCATE TABLE roles RESTART IDENTITY CASCADE"))
    yield
    with test_engine.begin() as conn:
        conn.execute(text("TRUNCATE TABLE roles RESTART IDENTITY CASCADE"))


@pytest.fixture()
def test_client_with_test_db() -> Generator[TestClient, None, None]:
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


def test_seed_roles_inserts_all_default_roles() -> None:
    """Seeding an empty roles table should insert the four canonical GoviPOS roles."""
    with TestingSessionLocal() as session:
        result = seed_roles(session)
        roles = session.scalars(select(Role).order_by(Role.id)).all()

    assert result.inserted == 4
    assert result.skipped == 0
    assert result.total == 4
    assert [(r.code, r.name) for r in roles] == [
        (item["code"], item["name"]) for item in DEFAULT_ROLES
    ]


def test_seed_roles_is_idempotent_and_prevents_duplicates() -> None:
    """Re-running seed_roles must not insert duplicates or alter existing role IDs."""
    with TestingSessionLocal() as session:
        first = seed_roles(session)
        first_ids = {r.code: r.id for r in session.scalars(select(Role)).all()}

        second = seed_roles(session)
        second_ids = {r.code: r.id for r in session.scalars(select(Role)).all()}

    assert first.inserted == 4
    assert second.inserted == 0
    assert second.skipped == 4
    assert second.total == 4
    assert second_ids == first_ids


def test_seed_roles_inserts_only_missing_roles() -> None:
    """When some roles already exist, seed_roles should insert only the missing ones."""
    with TestingSessionLocal() as session:
        session.add(Role(code="ADMIN", name="Admin"))
        session.commit()

        result = seed_roles(session)
        codes = session.scalars(select(Role.code).order_by(Role.code)).all()

    assert result.inserted == 3
    assert result.skipped == 1
    assert result.total == 4
    assert codes == ["ADMIN", "BRANCH_MANAGER", "CASHIER", "INVENTORY_MANAGER"]


def test_get_roles_returns_seeded_roles(test_client_with_test_db: TestClient) -> None:
    """GET /auth/roles should return all seeded roles with id, code, and name."""
    with TestingSessionLocal() as session:
        seed_roles(session)

    response = test_client_with_test_db.get("/auth/roles")

    assert response.status_code == 200
    assert response.headers["content-type"].startswith("application/json")
    body = response.json()
    assert len(body) == 4
    assert [(item["code"], item["name"]) for item in body] == [
        (item["code"], item["name"]) for item in DEFAULT_ROLES
    ]
    assert all(isinstance(item["id"], int) and item["id"] > 0 for item in body)


def test_get_roles_returns_empty_list_when_no_roles_exist(
    test_client_with_test_db: TestClient,
) -> None:
    """GET /auth/roles should return HTTP 200 with [] when the roles table is empty."""
    response = test_client_with_test_db.get("/auth/roles")

    assert response.status_code == 200
    assert response.json() == []


def test_get_roles_returns_503_when_database_unavailable() -> None:
    """GET /auth/roles should return HTTP 503 with a safe message on database failure."""
    previous_override = app.dependency_overrides.get(get_db)

    def _override_broken_db():
        yield _DisconnectedSession()

    app.dependency_overrides[get_db] = _override_broken_db
    try:
        with TestClient(app) as client:
            response = client.get("/auth/roles")
    finally:
        if previous_override is not None:
            app.dependency_overrides[get_db] = previous_override
        else:
            app.dependency_overrides.pop(get_db, None)

    assert response.status_code == 503
    body = response.json()
    assert body == {
        "detail": "Unable to load staff roles because the database is unavailable."
    }
    assert "postgresql" not in str(body).lower()
    assert "password" not in str(body).lower()
