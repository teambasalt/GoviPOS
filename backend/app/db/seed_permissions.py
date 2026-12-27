"""Idempotent CLI seeder for GoviPOS RBAC permissions and role-permission mappings.

Seeds all 26 canonical permission codes into ``permissions`` and links them to the four
existing staff roles (``ADMIN``, ``BRANCH_MANAGER``, ``CASHIER``, ``INVENTORY_MANAGER``)
in ``role_permissions`` without duplicating or overwriting existing records.

Usage (from the ``backend/`` directory):
    python -m app.db.seed_permissions                 # Seed govipos_dev (default)
    python -m app.db.seed_permissions --target test   # Seed govipos_test
"""

from __future__ import annotations

import argparse
from collections.abc import Mapping, Sequence
from dataclasses import dataclass
import re

from sqlalchemy import func, select
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.orm import Session

from app.db.seed_roles import DEFAULT_ROLES, seed_roles
from app.db.session import create_session_factory
from app.models.auth import Permission, Role, RolePermission

# Column length limits matching app.models.auth.Permission.
MAX_PERMISSION_CODE_LENGTH = 100
MAX_PERMISSION_DESCRIPTION_LENGTH = 255

_PERMISSION_CODE_REGEX = re.compile(r"^[A-Z][A-Z0-9_]*$", re.ASCII)


@dataclass(frozen=True)
class PermissionSeedSpec:
    """Immutable specification for a granular GoviPOS authorization permission."""

    code: str
    description: str


@dataclass(frozen=True)
class PermissionSeedResult:
    """Summary returned after running the idempotent permission and mapping seeder."""

    roles_inserted: int
    permissions_inserted: int
    permissions_skipped: int
    permissions_total: int
    mappings_inserted: int
    mappings_skipped: int
    mappings_total: int


# Canonical 26 permissions covering Admin, Branch Manager, Cashier, and Inventory modules.
DEFAULT_PERMISSIONS: tuple[PermissionSeedSpec, ...] = (
    # --- Admin & Enterprise Governance ---
    PermissionSeedSpec(
        code="DASHBOARD_ADMIN_VIEW",
        description="Access the Admin Dashboard overview and summary metrics.",
    ),
    PermissionSeedSpec(
        code="STAFF_VIEW",
        description="View and search registered staff directory and role assignment history.",
    ),
    PermissionSeedSpec(
        code="STAFF_REGISTER",
        description="Register new staff accounts with auto-generated Staff IDs.",
    ),
    PermissionSeedSpec(
        code="STAFF_ASSIGN_ROLE",
        description="Assign or update staff roles, branches, and account statuses.",
    ),
    PermissionSeedSpec(
        code="BRANCH_VIEW_ALL",
        description="View all branches and total branch counts across the enterprise.",
    ),
    PermissionSeedSpec(
        code="BRANCH_MANAGE",
        description="Create, update, activate, or deactivate branches and assign managers.",
    ),
    PermissionSeedSpec(
        code="POS_TERMINAL_MANAGE",
        description="View and manage POS terminals across branches.",
    ),
    PermissionSeedSpec(
        code="PERFORMANCE_ANALYSIS_VIEW",
        description="View Business Performance and Province-wise Sales analytics.",
    ),
    PermissionSeedSpec(
        code="REPORT_VIEW_ALL",
        description="View and export enterprise-wide multi-branch reports.",
    ),
    PermissionSeedSpec(
        code="SYSTEM_MONITORING_VIEW",
        description="View backend API, database, and active session monitoring.",
    ),
    PermissionSeedSpec(
        code="ALERT_VIEW_ALL",
        description="View system-wide sales, stock shortage, and expiry risk alerts.",
    ),
    # --- Branch Manager Operations ---
    PermissionSeedSpec(
        code="DASHBOARD_BRANCH_VIEW",
        description="Access the Branch Manager Dashboard.",
    ),
    PermissionSeedSpec(
        code="BRANCH_VIEW_OWN",
        description="View assigned branch details and operational status.",
    ),
    PermissionSeedSpec(
        code="SCHEME_MANAGE",
        description="Create, update, and soft-delete branch price or quantity schemes.",
    ),
    PermissionSeedSpec(
        code="SCHEME_VIEW_ACTIVE",
        description="View active schemes applicable to branch checkout transactions.",
    ),
    PermissionSeedSpec(
        code="REPORT_VIEW_BRANCH",
        description="View operational and sales reports scoped to the assigned branch.",
    ),
    PermissionSeedSpec(
        code="ALERT_VIEW_BRANCH",
        description="View stock shortage and expiry alerts scoped to the assigned branch.",
    ),
    # --- Cashier POS Operations ---
    PermissionSeedSpec(
        code="DASHBOARD_CASHIER_VIEW",
        description="Access the Cashier POS Dashboard.",
    ),
    PermissionSeedSpec(
        code="POS_CHECKOUT_EXECUTE",
        description="Execute cash and credit checkout sales transactions.",
    ),
    PermissionSeedSpec(
        code="CUSTOMER_CREDIT_MANAGE",
        description="Register, search, and update branch customer credit profiles.",
    ),
    PermissionSeedSpec(
        code="REFUND_REQUEST_CREATE",
        description="Submit customer POS refund requests for the assigned branch.",
    ),
    # --- Inventory & Product Catalog Operations ---
    PermissionSeedSpec(
        code="DASHBOARD_INVENTORY_VIEW",
        description="Access the Inventory Manager Dashboard.",
    ),
    PermissionSeedSpec(
        code="CATALOG_VIEW",
        description="View product categories and central product catalog items.",
    ),
    PermissionSeedSpec(
        code="CATALOG_PRODUCT_CREATE",
        description="Add new items to the central product catalog.",
    ),
    PermissionSeedSpec(
        code="SUPPLIER_CREATE",
        description="Register new agricultural suppliers.",
    ),
    PermissionSeedSpec(
        code="INVENTORY_BATCH_MANAGE",
        description="Manage branch GRN entries, stock batches, shortages, and disposal logs.",
    ),
)

# Canonical role-to-permissions matrix enforcing least-privilege separation across all 4 roles.
ROLE_PERMISSION_MATRIX: dict[str, tuple[str, ...]] = {
    "ADMIN": (
        "DASHBOARD_ADMIN_VIEW",
        "STAFF_VIEW",
        "STAFF_REGISTER",
        "STAFF_ASSIGN_ROLE",
        "BRANCH_VIEW_ALL",
        "BRANCH_MANAGE",
        "POS_TERMINAL_MANAGE",
        "PERFORMANCE_ANALYSIS_VIEW",
        "REPORT_VIEW_ALL",
        "SYSTEM_MONITORING_VIEW",
        "ALERT_VIEW_ALL",
        "CATALOG_VIEW",
    ),
    "BRANCH_MANAGER": (
        "DASHBOARD_BRANCH_VIEW",
        "BRANCH_VIEW_OWN",
        "SCHEME_MANAGE",
        "SCHEME_VIEW_ACTIVE",
        "REPORT_VIEW_BRANCH",
        "ALERT_VIEW_BRANCH",
        "CATALOG_VIEW",
    ),
    "CASHIER": (
        "DASHBOARD_CASHIER_VIEW",
        "BRANCH_VIEW_OWN",
        "POS_CHECKOUT_EXECUTE",
        "CUSTOMER_CREDIT_MANAGE",
        "REFUND_REQUEST_CREATE",
        "SCHEME_VIEW_ACTIVE",
        "CATALOG_VIEW",
    ),
    "INVENTORY_MANAGER": (
        "DASHBOARD_INVENTORY_VIEW",
        "BRANCH_VIEW_OWN",
        "CATALOG_VIEW",
        "CATALOG_PRODUCT_CREATE",
        "SUPPLIER_CREATE",
        "INVENTORY_BATCH_MANAGE",
        "ALERT_VIEW_BRANCH",
    ),
}


def validate_permission_seed_spec(spec: PermissionSeedSpec) -> dict[str, str]:
    """Validate and normalize a permission specification before database insertion."""
    code = (spec.code or "").strip().upper()
    if (
        not code
        or len(code) > MAX_PERMISSION_CODE_LENGTH
        or not _PERMISSION_CODE_REGEX.match(code)
    ):
        raise ValueError(
            f"Invalid permission code '{spec.code}'. Expected uppercase SNAKE_CASE <= 100 chars."
        )

    description = (spec.description or "").strip()
    if not description or len(description) > MAX_PERMISSION_DESCRIPTION_LENGTH:
        raise ValueError(
            "Permission description is required and must be 255 characters or fewer."
        )

    return {"code": code, "description": description}


def get_permissions_for_role(session: Session, role_code: str) -> set[str]:
    """Return the set of permission codes currently linked to ``role_code`` in PostgreSQL."""
    normalized_role = (role_code or "").strip().upper()
    if not normalized_role:
        return set()

    codes = session.scalars(
        select(Permission.code)
        .join(RolePermission, RolePermission.permission_id == Permission.id)
        .join(Role, Role.id == RolePermission.role_id)
        .where(Role.code == normalized_role)
    ).all()
    return set(codes)


def seed_permissions(
    session: Session,
    *,
    permissions: Sequence[PermissionSeedSpec] = DEFAULT_PERMISSIONS,
    role_matrix: Mapping[str, Sequence[str]] = ROLE_PERMISSION_MATRIX,
) -> PermissionSeedResult:
    """Idempotently seed default roles, permissions, and role-permission mappings."""
    validated_permissions = [validate_permission_seed_spec(spec) for spec in permissions]

    seen_codes: set[str] = set()
    for row in validated_permissions:
        code = row["code"]
        if code in seen_codes:
            raise ValueError(f"Duplicate permission code '{code}' in seed definitions.")
        seen_codes.add(code)

    canonical_role_codes = {item["code"] for item in DEFAULT_ROLES}
    for raw_role_code, perm_codes in role_matrix.items():
        norm_role = (raw_role_code or "").strip().upper()
        if norm_role not in canonical_role_codes:
            raise ValueError(
                f"Unknown role code '{raw_role_code}' in role-permission matrix."
            )
        for raw_perm in perm_codes:
            norm_perm = (raw_perm or "").strip().upper()
            if norm_perm not in seen_codes:
                raise ValueError(
                    f"Role '{norm_role}' references undefined permission '{raw_perm}'."
                )

    # 1. Ensure the 4 canonical roles exist first using the existing role seeder.
    role_result = seed_roles(session)

    # 2. Insert missing permissions without overwriting existing permission rows.
    perms_before = session.scalar(select(func.count(Permission.id))) or 0
    if validated_permissions:
        perm_stmt = (
            pg_insert(Permission)
            .values(validated_permissions)
            .on_conflict_do_nothing(index_elements=["code"])
        )
        session.execute(perm_stmt)
        session.flush()
    perms_after = session.scalar(select(func.count(Permission.id))) or 0
    perms_inserted = max(0, perms_after - perms_before)
    perms_skipped = len(validated_permissions) - perms_inserted

    # 3. Resolve database IDs dynamically by code (never hardcoding role_id or permission_id).
    roles_by_code = {
        role.code: role.id
        for role in session.scalars(
            select(Role).where(Role.code.in_(canonical_role_codes))
        ).all()
    }
    perms_by_code = {
        perm.code: perm.id
        for perm in session.scalars(
            select(Permission).where(Permission.code.in_(seen_codes))
        ).all()
    }

    desired_pairs: list[dict[str, int]] = []
    seen_pairs: set[tuple[int, int]] = set()
    for raw_role_code, perm_codes in role_matrix.items():
        role_id = roles_by_code[raw_role_code.strip().upper()]
        for raw_perm in perm_codes:
            perm_id = perms_by_code[raw_perm.strip().upper()]
            pair = (perm_id, role_id)
            if pair not in seen_pairs:
                seen_pairs.add(pair)
                desired_pairs.append({"permission_id": perm_id, "role_id": role_id})

    # 4. Insert missing role_permissions links without duplicating existing links.
    mappings_before = (
        session.scalar(select(func.count()).select_from(RolePermission)) or 0
    )
    if desired_pairs:
        mapping_stmt = (
            pg_insert(RolePermission)
            .values(desired_pairs)
            .on_conflict_do_nothing(index_elements=["permission_id", "role_id"])
        )
        session.execute(mapping_stmt)

    session.commit()

    mappings_after = (
        session.scalar(select(func.count()).select_from(RolePermission)) or 0
    )
    mappings_inserted = max(0, mappings_after - mappings_before)
    mappings_skipped = len(desired_pairs) - mappings_inserted

    return PermissionSeedResult(
        roles_inserted=role_result.inserted,
        permissions_inserted=perms_inserted,
        permissions_skipped=perms_skipped,
        permissions_total=perms_after,
        mappings_inserted=mappings_inserted,
        mappings_skipped=mappings_skipped,
        mappings_total=mappings_after,
    )


def seed_permissions_for_target(target: str = "dev") -> PermissionSeedResult:
    """Open a session for ``govipos_dev`` or ``govipos_test`` and seed RBAC permissions."""
    if target not in ("dev", "test"):
        raise ValueError("Target environment must be 'dev' or 'test'.")
    session_factory = create_session_factory(target=target)
    with session_factory() as session:
        return seed_permissions(session)


def main(argv: list[str] | None = None) -> int:
    """CLI entrypoint matching app.db.seed_roles and app.db.seed_branches conventions."""
    parser = argparse.ArgumentParser(
        description="Idempotently seed default GoviPOS permissions and role mappings."
    )
    parser.add_argument(
        "--target",
        choices=("dev", "test"),
        default="dev",
        help="Target database environment ('dev' for govipos_dev, 'test' for govipos_test).",
    )
    args = parser.parse_args(argv)

    result = seed_permissions_for_target(target=args.target)
    db_label = "govipos_test" if args.target == "test" else "govipos_dev"
    print(
        f"[{db_label}] Permission seeding complete: "
        f"{result.permissions_inserted} permissions inserted "
        f"({result.permissions_skipped} already present, {result.permissions_total} total); "
        f"{result.mappings_inserted} role mappings inserted "
        f"({result.mappings_skipped} already present, {result.mappings_total} total)."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
