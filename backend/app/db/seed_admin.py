"""Idempotent CLI seeder for bootstrapping the initial real GoviPOS Admin account.

Reads Admin details strictly from environment variables / git-ignored ``.env``,
auto-generates a unique ``EMP-12345`` Staff ID via ``staff_id_seq``, hashes the
password with Argon2id, and assigns the ``ADMIN`` role atomically.

Never hardcodes or logs passwords, ignores temporary dev/test accounts (``Temp ...``),
and skips creation safely if a real active Admin account already exists.

Usage (from the ``backend/`` directory):
    python -m app.db.seed_admin                 # Seed govipos_dev (default)
    python -m app.db.seed_admin --target test   # Seed govipos_test
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import os

from sqlalchemy import func, select
from sqlalchemy.orm import Session

# Import config first so git-ignored `.env` variables are loaded into os.environ.
from app.core import config as _config  # noqa: F401
from app.core.security import hash_password
from app.db.seed_permissions import seed_permissions
from app.db.seed_temp_staff import _TEMP_ACCOUNT_NAME_PREFIX
from app.db.session import create_session_factory
from app.db.staff_integrity import (
    ADMIN_ROLE_CODE,
    StaffValidationError,
    assign_single_active_role,
    generate_next_staff_id,
    normalize_and_validate_email,
    validate_password_strength,
)
from app.models.auth import Role, UserAccount, UserRole, UserStatus
from app.models.branch import Branch, BranchStatus

MIN_FULL_NAME_LENGTH = 2
MAX_FULL_NAME_LENGTH = 150

_PLACEHOLDER_PASSWORDS: frozenset[str] = frozenset(
    {
        "replace_with_strong_initial_admin_password",
        "replace_with_local_dev_seed_password",
        "your_secure_password",
        "your_secure_database_password",
    }
)


@dataclass(frozen=True)
class InitialAdminConfig:
    """Validated configuration for bootstrapping the initial real Admin account."""

    full_name: str
    raw_email: str
    plain_password: str
    branch_code: str | None = None


@dataclass(frozen=True)
class AdminSeedResult:
    """Safe summary returned after running the initial Admin bootstrap seeder."""

    created: bool
    skipped: bool
    staff_id: str
    email: str | None
    role_code: str
    reason: str


def validate_admin_full_name(full_name: str) -> str:
    """Validate and normalize the initial Admin's full name."""
    if not isinstance(full_name, str) or not full_name.strip():
        raise StaffValidationError(
            "Missing 'INITIAL_ADMIN_FULL_NAME'. Configure it in your local git-ignored '.env' file."
        )

    cleaned = " ".join(full_name.strip().split())
    if len(cleaned) < MIN_FULL_NAME_LENGTH or len(cleaned) > MAX_FULL_NAME_LENGTH:
        raise StaffValidationError(
            f"Admin full name must be between {MIN_FULL_NAME_LENGTH} and {MAX_FULL_NAME_LENGTH} characters."
        )
    if cleaned.startswith(_TEMP_ACCOUNT_NAME_PREFIX):
        raise StaffValidationError(
            f"Real Admin full name cannot start with '{_TEMP_ACCOUNT_NAME_PREFIX}'."
        )
    return cleaned


def resolve_initial_admin_config(
    *,
    full_name: str | None = None,
    email: str | None = None,
    password: str | None = None,
    branch_code: str | None = None,
) -> InitialAdminConfig:
    """Resolve and validate initial Admin inputs from overrides or environment variables."""
    raw_name = (
        full_name
        if full_name is not None
        else os.getenv("INITIAL_ADMIN_FULL_NAME", "")
    )
    raw_email = (
        email
        if email is not None
        else os.getenv("INITIAL_ADMIN_EMAIL", "")
    )
    raw_password = (
        password
        if password is not None
        else os.getenv("INITIAL_ADMIN_PASSWORD", "")
    )
    raw_branch = (
        branch_code
        if branch_code is not None
        else os.getenv("INITIAL_ADMIN_BRANCH_CODE", "")
    )

    validated_name = validate_admin_full_name(raw_name)

    if not isinstance(raw_email, str) or not raw_email.strip():
        raise StaffValidationError(
            "Missing 'INITIAL_ADMIN_EMAIL'. Configure it in your local git-ignored '.env' file."
        )

    if (
        not isinstance(raw_password, str)
        or not raw_password
        or raw_password.strip() in _PLACEHOLDER_PASSWORDS
    ):
        raise RuntimeError(
            "Missing or placeholder 'INITIAL_ADMIN_PASSWORD'. "
            "Set a real strong password in your local git-ignored '.env' file."
        )

    validated_password = validate_password_strength(raw_password)
    cleaned_branch = raw_branch.strip().upper() if isinstance(raw_branch, str) and raw_branch.strip() else None

    return InitialAdminConfig(
        full_name=validated_name,
        raw_email=raw_email.strip().lower(),
        plain_password=validated_password,
        branch_code=cleaned_branch,
    )


def find_existing_real_active_admin(session: Session) -> UserAccount | None:
    """Return an existing non-temporary ACTIVE account holding the active ADMIN role, if any."""
    return session.scalar(
        select(UserAccount)
        .join(UserRole, UserRole.user_id == UserAccount.id)
        .join(Role, Role.id == UserRole.role_id)
        .where(
            Role.code == ADMIN_ROLE_CODE,
            UserRole.is_active.is_(True),
            UserRole.revoked_at.is_(None),
            UserAccount.status == UserStatus.ACTIVE,
            ~UserAccount.full_name.startswith(_TEMP_ACCOUNT_NAME_PREFIX),
        )
        .order_by(UserAccount.id)
    )


def _resolve_optional_branch_id(session: Session, branch_code: str | None) -> int | None:
    """Resolve an optional branch code to an ACTIVE branch primary key."""
    if branch_code is None:
        return None

    branch = session.scalar(
        select(Branch).where(func.upper(Branch.branch_code) == branch_code.upper())
    )
    if branch is None:
        raise StaffValidationError(
            f"Configured INITIAL_ADMIN_BRANCH_CODE '{branch_code}' does not exist. "
            "Run 'python -m app.db.seed_branches' first or leave INITIAL_ADMIN_BRANCH_CODE empty."
        )
    if branch.status != BranchStatus.ACTIVE:
        raise StaffValidationError(
            f"Configured branch '{branch.branch_code}' is deactivated and cannot be assigned."
        )
    return branch.id


def seed_initial_admin(
    session: Session,
    *,
    full_name: str | None = None,
    email: str | None = None,
    password: str | None = None,
    branch_code: str | None = None,
) -> AdminSeedResult:
    """Idempotently create the initial real Admin account in one atomic transaction."""
    # 1. Validate inputs upfront before touching database records.
    cfg = resolve_initial_admin_config(
        full_name=full_name,
        email=email,
        password=password,
        branch_code=branch_code,
    )

    # 2. Ensure the 4 canonical roles and 26 RBAC permissions exist in PostgreSQL.
    seed_permissions(session)

    # 3. Skip safely if a real active Admin already exists (preserving existing accounts).
    existing_admin = find_existing_real_active_admin(session)
    if existing_admin is not None:
        return AdminSeedResult(
            created=False,
            skipped=True,
            staff_id=existing_admin.staff_id,
            email=existing_admin.email,
            role_code=ADMIN_ROLE_CODE,
            reason="active_admin_present",
        )

    # 4. Create the UserAccount and active ADMIN UserRole atomically; rollback completely on error.
    try:
        validated_email = normalize_and_validate_email(session, cfg.raw_email)
        resolved_branch_id = _resolve_optional_branch_id(session, cfg.branch_code)
        generated_staff_id = generate_next_staff_id(session)

        admin_account = UserAccount(
            staff_id=generated_staff_id,
            full_name=cfg.full_name,
            branch_id=resolved_branch_id,
            email=validated_email,
            password_hash=hash_password(cfg.plain_password),
            status=UserStatus.ACTIVE,
        )
        session.add(admin_account)
        session.flush()

        assign_single_active_role(
            session,
            account=admin_account,
            role_code=ADMIN_ROLE_CODE,
            branch_id=resolved_branch_id,
            assigned_by_user_id=admin_account.id,
        )
        session.commit()
    except Exception:
        session.rollback()
        raise

    return AdminSeedResult(
        created=True,
        skipped=False,
        staff_id=admin_account.staff_id,
        email=admin_account.email,
        role_code=ADMIN_ROLE_CODE,
        reason="created",
    )


def seed_initial_admin_for_target(target: str = "dev") -> AdminSeedResult:
    """Open a session for ``govipos_dev`` or ``govipos_test`` and run initial Admin seeding."""
    if target not in ("dev", "test"):
        raise ValueError("Target environment must be 'dev' or 'test'.")
    session_factory = create_session_factory(target=target)
    with session_factory() as session:
        return seed_initial_admin(session)


def main(argv: list[str] | None = None) -> int:
    """CLI entrypoint matching existing GoviPOS database seeders."""
    parser = argparse.ArgumentParser(
        description="Idempotently bootstrap the initial real GoviPOS Admin account."
    )
    parser.add_argument(
        "--target",
        choices=("dev", "test"),
        default="dev",
        help="Target database environment ('dev' for govipos_dev, 'test' for govipos_test).",
    )
    args = parser.parse_args(argv)

    result = seed_initial_admin_for_target(target=args.target)
    db_label = "govipos_test" if args.target == "test" else "govipos_dev"

    # Print only non-sensitive account metadata (never print passwords or hashes).
    if result.created:
        print(
            f"[{db_label}] Initial Admin created: "
            f"staff_id={result.staff_id}, email={result.email}, role={result.role_code}."
        )
    else:
        print(
            f"[{db_label}] Initial Admin seeding skipped ({result.reason}): "
            f"existing staff_id={result.staff_id}."
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
