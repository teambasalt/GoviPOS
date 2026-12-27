"""Idempotent CLI seeder for GoviPOS default agricultural retail branches.

Usage (from the ``backend/`` directory):
    python -m app.db.seed_branches                 # Seed govipos_dev (default)
    python -m app.db.seed_branches --target test   # Seed govipos_test
"""

from __future__ import annotations

import argparse
from collections.abc import Sequence
from dataclasses import dataclass
import re

from sqlalchemy import func, select
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.orm import Session

from app.db.session import create_session_factory
from app.models.branch import Branch, BranchStatus
from app.schemas import _SL_PHONE_REGEX

# Column length limits matching app.models.branch.Branch.
MAX_BRANCH_CODE_LENGTH = 50
MAX_BRANCH_NAME_LENGTH = 150
MAX_PROVINCE_LENGTH = 100
MAX_STREET_ADDRESS_LENGTH = 255
MAX_PHONE_LENGTH = 30

_BRANCH_CODE_REGEX = re.compile(r"^BR-[A-Z0-9]+-[A-Z0-9]+$", re.ASCII)


@dataclass(frozen=True)
class BranchSeedSpec:
    """Immutable specification for a default GoviPOS branch record."""

    branch_code: str
    branch_name: str
    province: str
    street_address: str
    phone: str
    status: BranchStatus = BranchStatus.ACTIVE


@dataclass(frozen=True)
class BranchSeedResult:
    """Summary returned after running the idempotent branch seeder."""

    inserted: int
    skipped: int
    total: int


# Default Sri Lankan agro-retail branches aligned with GoviPOS UI screens and provincial analytics.
DEFAULT_BRANCHES: tuple[BranchSeedSpec, ...] = (
    BranchSeedSpec(
        branch_code="BR-PIL-01",
        branch_name="Piliyandala #01",
        province="Western",
        street_address="No. 142, Horana Road, Piliyandala",
        phone="0112614400",
    ),
    BranchSeedSpec(
        branch_code="BR-DAM-02",
        branch_name="Dambulla #02",
        province="Central",
        street_address="No. 74/2, Kandy Road, Dambulla",
        phone="0662284510",
    ),
    BranchSeedSpec(
        branch_code="BR-KUR-03",
        branch_name="Kurunegala #03",
        province="North Western",
        street_address="No. 58, Colombo Road, Kurunegala",
        phone="0372223890",
    ),
    BranchSeedSpec(
        branch_code="BR-MAT-04",
        branch_name="Matara #04",
        province="Southern",
        street_address="No. 210, Akuressa Road, Matara",
        phone="0412226740",
    ),
    BranchSeedSpec(
        branch_code="BR-BAD-05",
        branch_name="Badulla #05",
        province="Uva",
        street_address="No. 35, Bandarawela Road, Badulla",
        phone="0552224180",
    ),
)


def validate_branch_seed_spec(spec: BranchSeedSpec) -> dict[str, object]:
    """Validate and normalize a branch specification before database insertion."""
    code = (spec.branch_code or "").strip().upper()
    if not code or len(code) > MAX_BRANCH_CODE_LENGTH or not _BRANCH_CODE_REGEX.match(code):
        raise ValueError(
            f"Invalid branch_code '{spec.branch_code}'. Expected format like 'BR-PIL-01'."
        )

    name = (spec.branch_name or "").strip()
    if not name or len(name) > MAX_BRANCH_NAME_LENGTH:
        raise ValueError("Branch name is required and must be 150 characters or fewer.")

    province = (spec.province or "").strip()
    if not province or len(province) > MAX_PROVINCE_LENGTH:
        raise ValueError("Branch province is required and must be 100 characters or fewer.")

    address = (spec.street_address or "").strip()
    if not address or len(address) > MAX_STREET_ADDRESS_LENGTH:
        raise ValueError("Branch street address is required and must be 255 characters or fewer.")

    # Reuse the project's Sri Lankan phone format rule from app.schemas.
    phone = re.sub(r"\s+", "", (spec.phone or "").strip())
    if not phone or len(phone) > MAX_PHONE_LENGTH or not _SL_PHONE_REGEX.match(phone):
        raise ValueError(
            f"Branch phone '{spec.phone}' must be a valid Sri Lankan phone number."
        )

    return {
        "branch_code": code,
        "branch_name": name,
        "province": province,
        "street_address": address,
        "phone": phone,
        "status": spec.status,
    }


def seed_branches(
    session: Session,
    *,
    branches: Sequence[BranchSeedSpec] = DEFAULT_BRANCHES,
) -> BranchSeedResult:
    """Insert missing default branches without modifying or duplicating existing branches."""
    if not branches:
        total_now = session.scalar(select(func.count(Branch.id))) or 0
        return BranchSeedResult(inserted=0, skipped=0, total=total_now)

    validated_rows = [validate_branch_seed_spec(spec) for spec in branches]

    # Check for duplicate branch codes inside the provided seed list itself.
    seen_codes: set[str] = set()
    for row in validated_rows:
        code_str = str(row["branch_code"])
        if code_str in seen_codes:
            raise ValueError(f"Duplicate branch_code '{code_str}' in branch seed definitions.")
        seen_codes.add(code_str)

    # Filter out any branch codes that already exist (case-insensitively) to preserve existing data.
    existing_upper_codes = set(
        session.scalars(
            select(func.upper(Branch.branch_code)).where(
                func.upper(Branch.branch_code).in_(seen_codes)
            )
        ).all()
    )
    rows_to_insert = [
        row for row in validated_rows if str(row["branch_code"]) not in existing_upper_codes
    ]

    before_count = session.scalar(select(func.count(Branch.id))) or 0

    if rows_to_insert:
        # Use PostgreSQL ON CONFLICT DO NOTHING so concurrent runs never fail or overwrite rows.
        stmt = (
            pg_insert(Branch)
            .values(rows_to_insert)
            .on_conflict_do_nothing(index_elements=["branch_code"])
        )
        session.execute(stmt)
        session.commit()

    after_count = session.scalar(select(func.count(Branch.id))) or 0
    inserted = max(0, after_count - before_count)
    skipped = len(validated_rows) - inserted
    return BranchSeedResult(inserted=inserted, skipped=skipped, total=after_count)


def seed_branches_for_target(target: str = "dev") -> BranchSeedResult:
    """Open a session for ``govipos_dev`` or ``govipos_test`` and seed default branches."""
    if target not in ("dev", "test"):
        raise ValueError("Target environment must be 'dev' or 'test'.")
    session_factory = create_session_factory(target=target)
    with session_factory() as session:
        return seed_branches(session)


def main(argv: list[str] | None = None) -> int:
    """CLI entrypoint matching app.db.seed_roles conventions."""
    parser = argparse.ArgumentParser(
        description="Idempotently seed default GoviPOS branches into PostgreSQL."
    )
    parser.add_argument(
        "--target",
        choices=("dev", "test"),
        default="dev",
        help="Target database environment ('dev' for govipos_dev, 'test' for govipos_test).",
    )
    args = parser.parse_args(argv)

    result = seed_branches_for_target(target=args.target)
    db_label = "govipos_test" if args.target == "test" else "govipos_dev"
    print(
        f"[{db_label}] Branch seeding complete: "
        f"{result.inserted} inserted, {result.skipped} already present, {result.total} total."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
