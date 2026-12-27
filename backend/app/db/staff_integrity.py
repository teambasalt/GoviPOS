"""Reusable database and validation helpers for staff accounts, branches, and single-role history.

Shared across:
- Initial Admin seeding (Phase 02 Subtask 2.4)
- Staff Registration (Phase 05)
- Assign Role & Staff Access Management (Phase 06)

All database writes use ``session.flush()`` without calling ``session.commit()`` so callers can
combine multiple operations inside one atomic PostgreSQL transaction.
"""

from __future__ import annotations

from datetime import datetime, timezone
import re

from sqlalchemy import func, select, text
from sqlalchemy.orm import Session

from app.models.auth import Role, UserAccount, UserRole, UserStatus
from app.models.branch import Branch, BranchStatus
from app.schemas import normalize_role_code_value, validate_staff_id_value

# Canonical role codes matching app.db.seed_roles.DEFAULT_ROLES.
ADMIN_ROLE_CODE = "ADMIN"
BRANCH_MANAGER_ROLE_CODE = "BRANCH_MANAGER"
BRANCH_REQUIRED_ROLE_CODES: frozenset[str] = frozenset(
    {
        "BRANCH_MANAGER",
        "CASHIER",
        "INVENTORY_MANAGER",
    }
)

# Staff ID generation limits for canonical EMP-12345 format (5 digits: 00001..99999).
MAX_STAFF_ID_NUMBER = 99_999
_EMP_DB_PATTERN = "^EMP-[0-9]{5}$"

# Full name, email & password validation constants aligned with user_accounts column types.
MIN_FULL_NAME_LENGTH = 2
MAX_FULL_NAME_LENGTH = 150
TEMP_STAFF_NAME_PREFIX = "Temp "
MAX_EMAIL_LENGTH = 255
MIN_PASSWORD_LENGTH = 8
MAX_PASSWORD_LENGTH = 128

_EMAIL_REGEX = re.compile(r"^[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}$", re.ASCII)
_UPPERCASE_REGEX = re.compile(r"[A-Z]")
_LOWERCASE_REGEX = re.compile(r"[a-z]")
_DIGIT_REGEX = re.compile(r"\d")
_SPECIAL_CHAR_REGEX = re.compile(r"[^A-Za-z0-9\s]")


class StaffValidationError(ValueError):
    """Raised when a staff account input, password, role, or branch assignment is invalid."""


class DuplicateStaffError(StaffValidationError):
    """Raised when a unique staff identifier (such as email or Staff ID) already exists."""

    def __init__(self, message: str, *, field: str) -> None:
        super().__init__(message)
        self.field = field


def generate_next_staff_id(session: Session) -> str:
    """Auto-generate the next unique Staff ID in canonical ``EMP-12345`` format.

    Synchronizes PostgreSQL ``staff_id_seq`` past any existing ``EMP-XXXXX`` records first so
    generated IDs never collide with previously seeded or registered accounts.
    """
    max_existing: int = (
        session.execute(
            text(
                """
                SELECT COALESCE(MAX(CAST(SUBSTRING(staff_id FROM 5) AS INTEGER)), 0)
                FROM user_accounts
                WHERE staff_id ~ :pattern
                """
            ),
            {"pattern": _EMP_DB_PATTERN},
        ).scalar_one()
        or 0
    )

    seq_row = session.execute(
        text("SELECT last_value, is_called FROM staff_id_seq")
    ).one()
    last_value = int(seq_row[0])
    is_called = bool(seq_row[1])
    current_issued = last_value if is_called else 0

    # Advance the sequence if existing rows in user_accounts have higher EMP numbers.
    if max_existing > current_issued:
        session.execute(
            text("SELECT setval('staff_id_seq', :max_val, true)"),
            {"max_val": max_existing},
        )

    while True:
        next_number = int(
            session.execute(text("SELECT nextval('staff_id_seq')")).scalar_one()
        )
        if next_number > MAX_STAFF_ID_NUMBER:
            raise StaffValidationError(
                "Maximum Staff ID capacity (EMP-99999) has been reached."
            )

        candidate = validate_staff_id_value(f"EMP-{next_number:05d}")
        already_taken = session.scalar(
            select(UserAccount.id).where(UserAccount.staff_id == candidate)
        )
        if already_taken is None:
            return candidate


def normalize_and_validate_email(
    session: Session,
    email: str,
    *,
    exclude_user_id: int | None = None,
) -> str:
    """Trim, lowercase, validate format, and enforce case-insensitive email uniqueness."""
    if not isinstance(email, str) or not email.strip():
        raise StaffValidationError("Work email is required.")

    normalized = email.strip().lower()
    if len(normalized) > MAX_EMAIL_LENGTH:
        raise StaffValidationError(
            f"Work email must be {MAX_EMAIL_LENGTH} characters or fewer."
        )
    if ".." in normalized or not _EMAIL_REGEX.match(normalized):
        raise StaffValidationError("Please enter a valid work email address.")

    local_part, domain_part = normalized.split("@", 1)
    if (
        local_part.startswith(".")
        or local_part.endswith(".")
        or domain_part.startswith("-")
        or domain_part.startswith(".")
    ):
        raise StaffValidationError("Please enter a valid work email address.")

    duplicate_query = select(UserAccount.id).where(
        func.lower(UserAccount.email) == normalized
    )
    if exclude_user_id is not None:
        duplicate_query = duplicate_query.where(UserAccount.id != exclude_user_id)

    if session.scalar(duplicate_query) is not None:
        raise DuplicateStaffError(
            f"A staff account with email '{normalized}' already exists.",
            field="email",
        )

    return normalized


def validate_password_strength(plain_password: str) -> str:
    """Validate strong password rules before Argon2id hashing without altering the password."""
    if not isinstance(plain_password, str) or not plain_password:
        raise StaffValidationError("Password is required.")
    if len(plain_password) < MIN_PASSWORD_LENGTH:
        raise StaffValidationError(
            f"Password must be at least {MIN_PASSWORD_LENGTH} characters long."
        )
    if len(plain_password) > MAX_PASSWORD_LENGTH:
        raise StaffValidationError(
            f"Password must be {MAX_PASSWORD_LENGTH} characters or fewer."
        )
    if any(ch.isspace() for ch in plain_password):
        raise StaffValidationError("Password cannot contain spaces.")
    if not _UPPERCASE_REGEX.search(plain_password):
        raise StaffValidationError(
            "Password must include at least one uppercase letter."
        )
    if not _LOWERCASE_REGEX.search(plain_password):
        raise StaffValidationError(
            "Password must include at least one lowercase letter."
        )
    if not _DIGIT_REGEX.search(plain_password):
        raise StaffValidationError("Password must include at least one number.")
    if not _SPECIAL_CHAR_REGEX.search(plain_password):
        raise StaffValidationError(
            "Password must include at least one special character (e.g., #, @, !)."
        )

    return plain_password


def validate_staff_full_name(
    full_name: str,
    *,
    field_label: str = "Full name",
    disallow_temp_prefix: bool = True,
) -> str:
    """Validate and normalize a staff member's full name for registration and seeding."""
    if not isinstance(full_name, str) or not full_name.strip():
        raise StaffValidationError(f"{field_label} is required.")

    cleaned = " ".join(full_name.strip().split())
    if len(cleaned) < MIN_FULL_NAME_LENGTH or len(cleaned) > MAX_FULL_NAME_LENGTH:
        raise StaffValidationError(
            f"{field_label} must be between {MIN_FULL_NAME_LENGTH} and {MAX_FULL_NAME_LENGTH} characters."
        )
    if disallow_temp_prefix and cleaned.startswith(TEMP_STAFF_NAME_PREFIX):
        raise StaffValidationError(
            f"Real staff {field_label.lower()} cannot start with '{TEMP_STAFF_NAME_PREFIX}'."
        )
    return cleaned


def get_role_by_code(session: Session, role_code: str) -> Role:
    """Load an existing Role record by its canonical code (e.g., ADMIN, CASHIER)."""
    try:
        normalized_code = normalize_role_code_value(role_code)
    except ValueError as exc:
        raise StaffValidationError("Please select a valid staff role.") from exc

    role = session.scalar(select(Role).where(Role.code == normalized_code))
    if role is None:
        raise StaffValidationError(f"Role '{normalized_code}' does not exist.")
    return role


def get_active_user_role(session: Session, user_id: int) -> UserRole | None:
    """Return the single active, unrevoked UserRole record for ``user_id``, if any."""
    return session.scalar(
        select(UserRole).where(
            UserRole.user_id == user_id,
            UserRole.is_active.is_(True),
            UserRole.revoked_at.is_(None),
        )
    )


def validate_branch_for_role(
    session: Session,
    role_code: str,
    branch_id: int | None,
) -> Branch | None:
    """Validate branch selection rules for operational roles and global ADMIN accounts."""
    role = get_role_by_code(session, role_code)

    if role.code in BRANCH_REQUIRED_ROLE_CODES and branch_id is None:
        raise StaffValidationError(
            f"An active store branch must be assigned for the {role.name} role."
        )

    if branch_id is None:
        return None

    branch = session.get(Branch, branch_id)
    if branch is None:
        raise StaffValidationError("Selected store branch does not exist.")
    if branch.status != BranchStatus.ACTIVE:
        raise StaffValidationError(
            f"Branch '{branch.branch_name}' is deactivated and cannot be assigned."
        )

    return branch


def sync_branch_manager_link(
    session: Session,
    *,
    account: UserAccount,
    active_role_code: str | None,
    target_branch: Branch | None,
) -> None:
    """Keep ``branches.manager_id`` synchronized when assigning or revoking a Branch Manager."""
    should_manage_target = (
        active_role_code == BRANCH_MANAGER_ROLE_CODE
        and account.status == UserStatus.ACTIVE
        and target_branch is not None
    )

    previously_managed = session.scalars(
        select(Branch).where(Branch.manager_id == account.id)
    ).all()

    for old_branch in previously_managed:
        if not should_manage_target or old_branch.id != target_branch.id:  # type: ignore[union-attr]
            old_branch.manager_id = None

    # Flush cleared manager_id links first so uq_branches_manager_id is never violated.
    session.flush()

    if should_manage_target and target_branch is not None:
        target_branch.manager_id = account.id
        session.flush()


def assign_single_active_role(
    session: Session,
    *,
    account: UserAccount,
    role_code: str,
    branch_id: int | None = None,
    assigned_by_user_id: int | None = None,
) -> UserRole:
    """Assign exactly one active role to ``account`` while preserving previous role history.

    - Validates the role code and branch rules first.
    - If ``account`` already holds a different active role, marks that row inactive with
      ``revoked_at = now()`` instead of deleting it.
    - Updates ``account.branch_id`` and synchronizes ``branches.manager_id`` within the
      same transaction (using ``session.flush()`` so the caller controls ``session.commit()``).
    """
    if account.id is None:
        session.flush()

    target_role = get_role_by_code(session, role_code)
    target_branch = validate_branch_for_role(session, target_role.code, branch_id)
    resolved_branch_id = target_branch.id if target_branch is not None else None

    current_active = get_active_user_role(session, account.id)

    account.branch_id = resolved_branch_id

    # If the staff member already holds this exact active role, update branch scope in place.
    if current_active is not None and current_active.role_id == target_role.id:
        current_active.branch_id = resolved_branch_id
        sync_branch_manager_link(
            session,
            account=account,
            active_role_code=target_role.code,
            target_branch=target_branch,
        )
        return current_active

    # Revoke the previous active role row to preserve history and free the partial unique index.
    if current_active is not None:
        current_active.is_active = False
        current_active.revoked_at = datetime.now(timezone.utc)
        session.flush()

    new_assignment = UserRole(
        user_id=account.id,
        role_id=target_role.id,
        branch_id=resolved_branch_id,
        assigned_by=assigned_by_user_id,
        is_active=True,
        revoked_at=None,
    )
    session.add(new_assignment)
    session.flush()

    sync_branch_manager_link(
        session,
        account=account,
        active_role_code=target_role.code,
        target_branch=target_branch,
    )
    return new_assignment
