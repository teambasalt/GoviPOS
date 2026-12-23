"""Idempotent CLI seeder for GoviPOS default staff roles.

Usage (from the ``backend/`` directory):
    python -m app.db.seed_roles                 # Seed govipos_dev (default)
    python -m app.db.seed_roles --target test   # Seed govipos_test
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass

from sqlalchemy import func, select
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.orm import Session

from app.db.session import create_session_factory
from app.models.auth import Role

# Canonical GoviPOS staff roles aligned with the login ER schema and JavaFX UI.
DEFAULT_ROLES: tuple[dict[str, str], ...] = (
    {"code": "ADMIN", "name": "Admin"},
    {"code": "BRANCH_MANAGER", "name": "Branch Manager"},
    {"code": "CASHIER", "name": "Cashier"},
    {"code": "INVENTORY_MANAGER", "name": "Inventory Manager"},
)


@dataclass(frozen=True)
class SeedResult:
    """Summary returned after running the idempotent role seeder."""

    inserted: int
    skipped: int
    total: int


def seed_roles(session: Session) -> SeedResult:
    """Insert missing default roles without duplicating existing role codes."""
    before_count = session.scalar(select(func.count(Role.id))) or 0

    stmt = (# Skip existing role codes so running the script multiple times never creates duplicates.
        pg_insert(Role)
        .values(list(DEFAULT_ROLES))
        .on_conflict_do_nothing(index_elements=["code"])
    )
    session.execute(stmt)
    session.commit()

    after_count = session.scalar(select(func.count(Role.id))) or 0 # Count rows before and after insert to report how many roles were newly added.
    inserted = max(0, after_count - before_count)
    skipped = len(DEFAULT_ROLES) - inserted
    return SeedResult(inserted=inserted, skipped=skipped, total=after_count)


def seed_roles_for_target(target: str = "dev") -> SeedResult:
    """Open a session for ``govipos_dev`` or ``govipos_test`` and seed default roles."""
    session_factory = create_session_factory(target=target)
    with session_factory() as session:
        return seed_roles(session)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Idempotently seed default GoviPOS roles into PostgreSQL."
    )
    parser.add_argument(
        "--target",
        choices=("dev", "test"),
        default="dev",
        help="Target database environment ('dev' for govipos_dev, 'test' for govipos_test).",
    )
    args = parser.parse_args(argv)

    result = seed_roles_for_target(target=args.target)
    db_label = "govipos_test" if args.target == "test" else "govipos_dev"
    print(
        f"[{db_label}] Role seeding complete: "
        f"{result.inserted} inserted, {result.skipped} already present, {result.total} total."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
