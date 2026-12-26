"""Automated integration and error-handling tests for GET /health."""

from __future__ import annotations

from collections.abc import Generator

import pytest
from fastapi.testclient import TestClient
from sqlalchemy.exc import OperationalError
from sqlalchemy.orm import Session

from app.database import get_db
from app.db.session import create_session_factory
from app.main import app

TestingSessionLocal = create_session_factory("test")


def _override_test_get_db() -> Generator[Session, None, None]:
    """Yield a session connected to `govipos_test` (`TEST_DATABASE_URL`)."""
    db = TestingSessionLocal()
    try:
        yield db
    finally:
        db.close()


class _DisconnectedSession:
    """Stub database session simulating a PostgreSQL connection failure."""

    def execute(self, *_args, **_kwargs):
        raise OperationalError(
            statement="SELECT 1",
            params={},
            orig=OSError("Simulated PostgreSQL connection failure"),
        )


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


def test_health_check_returns_200_when_database_connected(
    test_client_with_test_db: TestClient,
) -> None:
    """GET /health should verify PostgreSQL connectivity and return structured JSON."""
    response = test_client_with_test_db.get("/health")

    assert response.status_code == 200
    assert response.headers["content-type"].startswith("application/json")
    assert response.json() == {
        "status": "ok",
        "service": "govipos-api",
        "database": "connected",
    }


def test_health_check_returns_503_when_database_unavailable() -> None:
    """GET /health should return 503 with a safe message when PostgreSQL cannot be queried."""
    previous_override = app.dependency_overrides.get(get_db)

    def _override_broken_db():
        yield _DisconnectedSession()

    app.dependency_overrides[get_db] = _override_broken_db
    try:
        with TestClient(app) as client:
            response = client.get("/health")
    finally:
        if previous_override is not None:
            app.dependency_overrides[get_db] = previous_override
        else:
            app.dependency_overrides.pop(get_db, None)

    assert response.status_code == 503
    body = response.json()
    assert body == {"detail": "Database connection unavailable."}
    assert "postgresql" not in str(body).lower()
    assert "password" not in str(body).lower()

