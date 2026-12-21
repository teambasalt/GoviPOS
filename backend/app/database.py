"""Unified FastAPI database session dependency and compatibility exports.

Delegates Base, engine, and SessionLocal creation to `app.core.config` and `app.db`
so all routers (`routes.py`, future auth routers, etc.) share a single metadata
registry and connection pool.
"""

from __future__ import annotations

from collections.abc import Generator
from sqlalchemy.orm import Session

from app.core.config import get_database_url
from app.db.base import Base
from app.db.session import create_db_engine, create_session_factory

DATABASE_URL = get_database_url("dev")
engine = create_db_engine("dev")
SessionLocal = create_session_factory("dev")


def get_db() -> Generator[Session, None, None]:
    """FastAPI dependency that yields a database session and closes it afterwards."""
    db = SessionLocal()
    try:
        yield db
    finally:
        db.close()


__all__ = ["Base", "DATABASE_URL", "SessionLocal", "engine", "get_db"]
