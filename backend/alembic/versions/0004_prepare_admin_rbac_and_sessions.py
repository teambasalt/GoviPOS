"""prepare admin rbac constraints, staff id sequence, and user sessions

Revision ID: 0004_admin_rbac_sessions
Revises: 8a4e91c2b7d0
Create Date: 2026-12-27 01:20:00.000000
"""

from __future__ import annotations

from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


# Alembic revision identifiers.
# Runs right after the 8a4e91c2b7d0 merge migration so upgrades and downgrades stay linear.
revision: str = "0004_admin_rbac_sessions"
down_revision: Union[str, Sequence[str], None] = "8a4e91c2b7d0"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    """Apply Phase 02 database additions for Staff IDs, RBAC rules, and login sessions."""
    # 1. Create the number sequence for auto-generating Staff IDs (like EMP-00001).
    # If staff records already exist (for example EMP-00001 to EMP-00005), move the sequence
    # forward to the highest existing number so the next generated ID will be EMP-00006.
    op.execute(sa.text("CREATE SEQUENCE IF NOT EXISTS staff_id_seq START WITH 1 INCREMENT BY 1"))
    op.execute(
        sa.text(
            """
            SELECT CASE
                WHEN COALESCE(
                    (SELECT MAX(CAST(SUBSTRING(staff_id FROM 5) AS INTEGER))
                     FROM user_accounts
                     WHERE staff_id ~ '^EMP-[0-9]{5}$'),
                    0
                ) > 0
                THEN setval(
                    'staff_id_seq',
                    (SELECT MAX(CAST(SUBSTRING(staff_id FROM 5) AS INTEGER))
                     FROM user_accounts
                     WHERE staff_id ~ '^EMP-[0-9]{5}$'),
                    true
                )
                ELSE setval('staff_id_seq', 1, false)
            END
            """
        )
    )

    # 2. Block duplicate staff emails even if typed with different capital letters
    # (for example Admin@govipos.lk vs admin@govipos.lk). Accounts without an email (NULL) are ignored.
    op.create_index(
        "ix_user_accounts_email_lower",
        "user_accounts",
        [sa.text("lower(email)")],
        unique=True,
        postgresql_where=sa.text("email IS NOT NULL"),
    )

    # 3. Make sure each staff member has only ONE active role at any time.
    # Also enforce that active roles have no revoked_at date, while old (inactive) roles must have one.
    op.create_index(
        "uq_user_roles_one_active_per_user",
        "user_roles",
        ["user_id"],
        unique=True,
        postgresql_where=sa.text("is_active = true"),
    )
    op.create_check_constraint(
        op.f("ck_user_roles_active_revoked_state"),
        "user_roles",
        "(is_active = true AND revoked_at IS NULL) OR (is_active = false AND revoked_at IS NOT NULL)",
    )

    # 4. Create the user_sessions table to track online logins on the server.
    # This lets us immediately invalidate a user's session when they log out, change roles, or get deactivated.
    op.create_table(
        "user_sessions",
        sa.Column("id", sa.Integer(), autoincrement=True, nullable=False),
        sa.Column("token_hash", sa.String(length=64), nullable=False),  # SHA-256 hash of the session token
        sa.Column("user_id", sa.Integer(), nullable=False),
        sa.Column("role_id", sa.Integer(), nullable=False),
        sa.Column("branch_id", sa.Integer(), nullable=True),
        sa.Column("is_active", sa.Boolean(), server_default=sa.text("true"), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.text("now()"), nullable=False),
        sa.Column("last_activity_at", sa.DateTime(timezone=True), server_default=sa.text("now()"), nullable=False),
        sa.Column("expires_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("revoked_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("revoked_reason", sa.String(length=50), nullable=True),
        sa.CheckConstraint(
            "(is_active = true AND revoked_at IS NULL) OR (is_active = false AND revoked_at IS NOT NULL)",
            name=op.f("ck_user_sessions_active_revoked_state"),
        ),
        sa.ForeignKeyConstraint(
            ["branch_id"],
            ["branches.id"],
            name=op.f("fk_user_sessions_branch_id_branches"),
            ondelete="SET NULL",
        ),
        sa.ForeignKeyConstraint(
            ["role_id"],
            ["roles.id"],
            name=op.f("fk_user_sessions_role_id_roles"),
            ondelete="RESTRICT",
        ),
        sa.ForeignKeyConstraint(
            ["user_id"],
            ["user_accounts.id"],
            name=op.f("fk_user_sessions_user_id_user_accounts"),
            ondelete="CASCADE",
        ),
        sa.PrimaryKeyConstraint("id", name=op.f("pk_user_sessions")),
    )
    # Add indexes on user_sessions so token and user lookups stay fast.
    op.create_index(op.f("ix_user_sessions_branch_id"), "user_sessions", ["branch_id"], unique=False)
    op.create_index(op.f("ix_user_sessions_role_id"), "user_sessions", ["role_id"], unique=False)
    op.create_index(op.f("ix_user_sessions_token_hash"), "user_sessions", ["token_hash"], unique=True)
    op.create_index(op.f("ix_user_sessions_user_id"), "user_sessions", ["user_id"], unique=False)


def downgrade() -> None:
    """Undo everything added in upgrade() in reverse order."""
    # Remove user_sessions indexes and table first.
    op.drop_index(op.f("ix_user_sessions_user_id"), table_name="user_sessions")
    op.drop_index(op.f("ix_user_sessions_token_hash"), table_name="user_sessions")
    op.drop_index(op.f("ix_user_sessions_role_id"), table_name="user_sessions")
    op.drop_index(op.f("ix_user_sessions_branch_id"), table_name="user_sessions")
    op.drop_table("user_sessions")

    # Remove the single-active-role rules from user_roles.
    op.drop_constraint(op.f("ck_user_roles_active_revoked_state"), "user_roles", type_="check")
    op.drop_index("uq_user_roles_one_active_per_user", table_name="user_roles")

    # Remove the lowercase email unique index from user_accounts.
    op.drop_index("ix_user_accounts_email_lower", table_name="user_accounts")

    # Drop the Staff ID number sequence.
    op.execute(sa.text("DROP SEQUENCE IF EXISTS staff_id_seq"))
