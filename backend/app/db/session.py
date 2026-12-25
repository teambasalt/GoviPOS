"""SQLAlchemy engine and session factory for GoviPOS PostgreSQL databases."""

from __future__ import annotations

from sqlalchemy import Engine, create_engine
from sqlalchemy.orm import Session, sessionmaker

from app.core.config import get_database_url


def create_db_engine(target: str = "dev", *, echo: bool = False) -> Engine:
    """Create a SQLAlchemy engine for ``govipos_dev`` or ``govipos_test``."""
    return create_engine(
        get_database_url(target=target),
        echo=echo,
        pool_pre_ping=True,
    )


def create_session_factory(target: str = "dev", *, echo: bool = False) -> sessionmaker[Session]:
    """Create a configured ``sessionmaker`` bound to the target database."""
    engine = create_db_engine(target=target, echo=echo)
    return sessionmaker(bind=engine, autoflush=False, autocommit=False, expire_on_commit=False)
