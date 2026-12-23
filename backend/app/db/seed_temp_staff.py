"""Duplicate-safe CLI seeder for temporary development/test staff accounts.

Creates five confirmed temporary staff accounts (`EMP-00001` to `EMP-00005` — four
`ACTIVE` role accounts plus one `INACTIVE` account for Function 05 status verification)
and assigns existing GoviPOS roles by `roles.code` (`ADMIN`, `BRANCH_MANAGER`,
`CASHIER`, `INVENTORY_MANAGER`) without recreating roles or touching non-temporary rows.

Temporary passwords are read strictly from the git-ignored `.env` file and are
never hardcoded in source control. Refuses to run when `APP_ENV` is `production`.

Usage (from the ``backend/`` directory):
    python -m app.db.seed_temp_staff                 # Seed govipos_dev (default)
    python -m app.db.seed_temp_staff --target test   # Seed govipos_test
"""

from __future__ import annotations

import argparse
import os
from dataclasses import dataclass
from typing import Mapping

from sqlalchemy import select
from sqlalchemy.orm import Session

# Import config first so `.env` is loaded before reading DEV_SEED_* variables.
from app.core import config as _config  # noqa: F401
from app.core.security import hash_password, verify_password
from app.db.session import create_session_factory
from app.models.auth import Role, UserAccount, UserRole, UserStatus

_PLACEHOLDER_PASSWORD = "replace_with_local_dev_seed_password"
_BLOCKED_ENVIRONMENTS = {"prod", "production"}
_TEMP_ACCOUNT_NAME_PREFIX = "Temp "


@dataclass(frozen=True)
class TempStaffSpec:
    """Definition of a temporary development/test staff account."""

    staff_id: str
    full_name: str
    role_code: str
    password_env_var: str
    status: UserStatus = UserStatus.ACTIVE
    fallback_password_env_var: str | None = None


TEMP_STAFF_SPECS: tuple[TempStaffSpec, ...] = (
    TempStaffSpec(
        staff_id="EMP-00001",
        full_name="Temp Admin User",
        role_code="ADMIN",
        password_env_var="DEV_SEED_ADMIN_PASSWORD",
        status=UserStatus.ACTIVE,
    ),
    TempStaffSpec(
        staff_id="EMP-00002",
        full_name="Temp Branch Manager",
        role_code="BRANCH_MANAGER",
        password_env_var="DEV_SEED_BRANCH_MANAGER_PASSWORD",
        status=UserStatus.ACTIVE,
    ),
    TempStaffSpec(
        staff_id="EMP-00003",
        full_name="Temp Cashier User",
        role_code="CASHIER",
        password_env_var="DEV_SEED_CASHIER_PASSWORD",
        status=UserStatus.ACTIVE,
    ),
    TempStaffSpec(
        staff_id="EMP-00004",
        full_name="Temp Inventory Manager",
        role_code="INVENTORY_MANAGER",
        password_env_var="DEV_SEED_INVENTORY_MANAGER_PASSWORD",
        status=UserStatus.ACTIVE,
    ),
    TempStaffSpec(
        staff_id="EMP-00005",
        full_name="Temp Inactive Cashier",
        role_code="CASHIER",
        password_env_var="DEV_SEED_INACTIVE_STAFF_PASSWORD",
        status=UserStatus.INACTIVE,
        fallback_password_env_var="DEV_SEED_CASHIER_PASSWORD",
    ),
)


@dataclass(frozen=True)
class TempStaffSeedResult:
    """Summary returned after running the duplicate-safe temporary staff seeder."""

    accounts_inserted: int
    accounts_skipped: int
    roles_assigned: int
    roles_skipped: int
    passwords_updated: int = 0
    statuses_updated: int = 0


def is_confirmed_temp_account(account: UserAccount, spec: TempStaffSpec) -> bool:
    """Verify an existing DB record is a confirmed temporary account before modifying it."""
    return (
        account.staff_id == spec.staff_id
        and isinstance(account.full_name, str)
        and account.full_name.startswith(_TEMP_ACCOUNT_NAME_PREFIX)
    )

# Prevent temporary dev accounts from ever being seeded into a production database.
def ensure_non_production_environment(app_env: str | None = None) -> None:
    """Block temporary staff seeding if APP_ENV indicates a production environment."""
    resolved_env = (app_env if app_env is not None else os.getenv("APP_ENV", "development")).strip().lower()
    if resolved_env in _BLOCKED_ENVIRONMENTS:
        raise RuntimeError(
            "Temporary staff seeding is disabled in production environments (APP_ENV=production)."
        )


def resolve_seed_passwords(
    overrides: Mapping[str, str] | None = None,
) -> dict[str, str]:
    """Resolve temporary seed passwords from overrides or git-ignored `.env` variables."""
    default_password = os.getenv("DEV_SEED_STAFF_PASSWORD", "").strip()
    resolved: dict[str, str] = {}

    for spec in TEMP_STAFF_SPECS:
        raw_password = ""
        if overrides is not None and spec.staff_id in overrides:
            raw_password = overrides[spec.staff_id]
        else:
            candidates = [
                os.getenv(spec.password_env_var, "").strip(),
                default_password,
            ]
            if spec.fallback_password_env_var:
                candidates.append(os.getenv(spec.fallback_password_env_var, "").strip())
            raw_password = next(
                (val for val in candidates if val and val != _PLACEHOLDER_PASSWORD),
                "",
            )

        if not raw_password or raw_password == _PLACEHOLDER_PASSWORD:
            raise RuntimeError(
                f"Missing temporary seed password for {spec.staff_id}. "
                f"Set '{spec.password_env_var}' or 'DEV_SEED_STAFF_PASSWORD' in your local git-ignored '.env' file."
            )
        resolved[spec.staff_id] = raw_password

    return resolved


def seed_temp_staff(
    session: Session,
    *,
    passwords: Mapping[str, str] | None = None,
    app_env: str | None = None,
) -> TempStaffSeedResult:
    """Idempotently seed temporary dev/test staff accounts and assign existing roles by code."""
    ensure_non_production_environment(app_env=app_env)
    resolved_passwords = resolve_seed_passwords(overrides=passwords)

# Match existing roles by role code so we never recreate or hardcode role IDs.
    required_codes = list(dict.fromkeys(spec.role_code for spec in TEMP_STAFF_SPECS))
    roles_by_code = {
        role.code: role
        for role in session.scalars(select(Role).where(Role.code.in_(required_codes))).all()
    }
    missing_codes = [code for code in required_codes if code not in roles_by_code]
    if missing_codes:
        raise RuntimeError(
            f"Missing required roles in database: {', '.join(missing_codes)}. "
            "Run 'python -m app.db.seed_roles' first."
        )

    accounts_inserted = 0
    accounts_skipped = 0
    passwords_updated = 0
    statuses_updated = 0
    roles_assigned = 0
    roles_skipped = 0

    for spec in TEMP_STAFF_SPECS:# Skip existing accounts and active role links so repeat runs stay duplicate-safe.
        target_password = resolved_passwords[spec.staff_id]
        account = session.scalar(
            select(UserAccount).where(UserAccount.staff_id == spec.staff_id)
        )
        if account is None:
            account = UserAccount(
                staff_id=spec.staff_id,
                full_name=spec.full_name,
                branch_id=None,
                email=None,
                password_hash=hash_password(target_password),
                status=spec.status,
            )
            session.add(account)
            session.flush()
            accounts_inserted += 1
        else:
            if not is_confirmed_temp_account(account, spec):
                raise RuntimeError(
                    f"Refusing to modify existing account {account.staff_id} ({account.full_name!r}) "
                    "because it is not a confirmed temporary staff account."
                )
            accounts_skipped += 1
            # Update the stored hash only if the temporary password in .env was changed.
            if not verify_password(target_password, account.password_hash):
                account.password_hash = hash_password(target_password)
                passwords_updated += 1
            if account.status != spec.status:
                account.status = spec.status
                statuses_updated += 1

        role = roles_by_code[spec.role_code]
        existing_assignment = session.scalar(
            select(UserRole).where(
                UserRole.user_id == account.id,
                UserRole.role_id == role.id,
                UserRole.is_active.is_(True),
            )
        )
        if existing_assignment is None:
            session.add(
                UserRole(
                    user_id=account.id,
                    role_id=role.id,
                    branch_id=None,
                    is_active=True,
                )
            )
            roles_assigned += 1
        else:
            roles_skipped += 1

    session.commit()

    return TempStaffSeedResult(
        accounts_inserted=accounts_inserted,
        accounts_skipped=accounts_skipped,
        roles_assigned=roles_assigned,
        roles_skipped=roles_skipped,
        passwords_updated=passwords_updated,
        statuses_updated=statuses_updated,
    )


def seed_temp_staff_for_target(target: str = "dev") -> TempStaffSeedResult:
    """Open a session for ``govipos_dev`` or ``govipos_test`` and run temporary staff seeding."""
    if target not in ("dev", "test"):
        raise ValueError("Temporary staff seeding is restricted to 'dev' and 'test' targets.")
    session_factory = create_session_factory(target=target)
    with session_factory() as session:
        return seed_temp_staff(session)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Idempotently seed temporary dev/test GoviPOS staff accounts (EMP-00001..EMP-00005)."
    )
    parser.add_argument(
        "--target",
        choices=("dev", "test"),
        default="dev",
        help="Target database environment ('dev' for govipos_dev, 'test' for govipos_test).",
    )
    args = parser.parse_args(argv)

    result = seed_temp_staff_for_target(target=args.target)
    db_label = "govipos_test" if args.target == "test" else "govipos_dev"
    print(
        f"[{db_label}] Temporary staff seeding complete: "
        f"{result.accounts_inserted} accounts inserted, {result.accounts_skipped} already present "
        f"({result.passwords_updated} password hashes synced, {result.statuses_updated} statuses synced); "
        f"{result.roles_assigned} role assignments created, {result.roles_skipped} already present."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
