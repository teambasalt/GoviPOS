"""Login, Session, and Role-Based Access Control (RBAC) ORM models.

Defines the authentication, session management, and authorization tables:
- ``roles``
- ``permissions``
- ``role_permissions``
- ``user_accounts``
- ``user_roles``
- ``user_sessions``
"""

from __future__ import annotations

import enum
from datetime import datetime
from typing import TYPE_CHECKING

from sqlalchemy import (
    Boolean,
    CheckConstraint,
    DateTime,
    Enum,
    ForeignKey,
    Index,
    Integer,
    Sequence,
    String,
    func,
    text,
)
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.db.base import Base

if TYPE_CHECKING:
    from app.models.branch import Branch

# Database sequence that gives us the next number for Staff IDs (like EMP-00001, EMP-00002).
# Linking it to Base.metadata makes sure test databases also create this sequence automatically.
STAFF_ID_SEQ = Sequence("staff_id_seq", start=1, increment=1, metadata=Base.metadata)


class UserStatus(str, enum.Enum):
    """Account status values for staff accounts and dashboard status indicators."""

    ACTIVE = "ACTIVE"
    INACTIVE = "INACTIVE"
    SUSPENDED = "SUSPENDED"


class Role(Base):
    """System role assigned to staff accounts (e.g., ADMIN, BRANCH_MANAGER, CASHIER, INVENTORY_MANAGER)."""

    __tablename__ = "roles"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    code: Mapped[str] = mapped_column(String(50), unique=True, nullable=False, index=True)
    name: Mapped[str] = mapped_column(String(100), nullable=False)

    # Relationships
    role_permissions: Mapped[list[RolePermission]] = relationship(
        "RolePermission",
        back_populates="role",
        cascade="all, delete-orphan",
    )
    user_roles: Mapped[list[UserRole]] = relationship(
        "UserRole",
        back_populates="role",
    )


class Permission(Base):
    """Granular authorization permission linked to roles via ``role_permissions``."""

    __tablename__ = "permissions"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    code: Mapped[str] = mapped_column(String(100), unique=True, nullable=False, index=True)
    description: Mapped[str] = mapped_column(String(255), nullable=False)

    # Relationships
    role_permissions: Mapped[list[RolePermission]] = relationship(
        "RolePermission",
        back_populates="permission",
        cascade="all, delete-orphan",
    )


class RolePermission(Base):
    """Many-to-many association table mapping permissions to roles."""

    __tablename__ = "role_permissions"

    permission_id: Mapped[int] = mapped_column(
        Integer,
        ForeignKey("permissions.id", ondelete="CASCADE"),
        primary_key=True,
    )
    role_id: Mapped[int] = mapped_column(
        Integer,
        ForeignKey("roles.id", ondelete="CASCADE"),
        primary_key=True,
    )

    # Relationships
    permission: Mapped[Permission] = relationship(
        "Permission",
        back_populates="role_permissions",
    )
    role: Mapped[Role] = relationship(
        "Role",
        back_populates="role_permissions",
    )


class UserAccount(Base):
    """Staff login account storing credentials, branch assignment, and account status."""

    __tablename__ = "user_accounts"
    __table_args__ = (
        # Make sure two staff accounts cannot share the same email (even with different uppercase/lowercase letters).
        # Temporary test accounts with no email (NULL) are still allowed.
        Index(
            "ix_user_accounts_email_lower",
            func.lower(text("email")),
            unique=True,
            postgresql_where=text("email IS NOT NULL"),
        ),
    )

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    staff_id: Mapped[str] = mapped_column(String(50), unique=True, nullable=False, index=True)
    full_name: Mapped[str] = mapped_column(String(150), nullable=False)
    branch_id: Mapped[int | None] = mapped_column(
        Integer,
        ForeignKey("branches.id", ondelete="SET NULL"),
        nullable=True,
        index=True,
    )
    email: Mapped[str | None] = mapped_column(String(255), unique=True, nullable=True)
    password_hash: Mapped[str] = mapped_column(String(255), nullable=False)
    status: Mapped[UserStatus] = mapped_column(
        Enum(UserStatus, name="user_account_status_enum"),
        nullable=False,
        default=UserStatus.ACTIVE,
        server_default=UserStatus.ACTIVE.value,
    )
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False,
        server_default=func.now(),
    )

    # Relationships
    branch: Mapped[Branch | None] = relationship(
        "Branch",
        foreign_keys=[branch_id],
        back_populates="staff_accounts",
    )
    managed_branch: Mapped[Branch | None] = relationship(
        "Branch",
        foreign_keys="Branch.manager_id",
        back_populates="manager",
        uselist=False,
    )
    user_roles: Mapped[list[UserRole]] = relationship(
        "UserRole",
        foreign_keys="UserRole.user_id",
        back_populates="user",
        cascade="all, delete-orphan",
    )
    assigned_roles_by_me: Mapped[list[UserRole]] = relationship(
        "UserRole",
        foreign_keys="UserRole.assigned_by",
        back_populates="assigner",
    )
    # All login sessions created for this staff account (deleted automatically if the account is deleted).
    sessions: Mapped[list[UserSession]] = relationship(
        "UserSession",
        back_populates="user",
        cascade="all, delete-orphan",
    )


class UserRole(Base):
    """Role assignment linking a staff account to a role (optionally scoped to a branch)."""

    __tablename__ = "user_roles"
    __table_args__ = (
        # A staff member can only have ONE active role at a time.
        # Old roles stay in this table with is_active=False so we keep the full role history.
        Index(
            "uq_user_roles_one_active_per_user",
            "user_id",
            unique=True,
            postgresql_where=text("is_active = true"),
        ),
        # Safety rule: an active role cannot have a revoked_at date,
        # and an inactive (old) role must have a revoked_at date.
        CheckConstraint(
            "(is_active = true AND revoked_at IS NULL) OR (is_active = false AND revoked_at IS NOT NULL)",
            name="active_revoked_state",
        ),
    )

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    role_id: Mapped[int] = mapped_column(
        Integer,
        ForeignKey("roles.id", ondelete="RESTRICT"),
        nullable=False,
        index=True,
    )
    assigned_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False,
        server_default=func.now(),
    )
    revoked_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True),
        nullable=True,
    )
    is_active: Mapped[bool] = mapped_column(
        Boolean,
        nullable=False,
        default=True,
        server_default=text("true"),
    )
    user_id: Mapped[int] = mapped_column(
        Integer,
        ForeignKey("user_accounts.id", ondelete="CASCADE"),
        nullable=False,
        index=True,
    )
    assigned_by: Mapped[int | None] = mapped_column(
        Integer,
        ForeignKey("user_accounts.id", ondelete="SET NULL"),
        nullable=True,
    )
    branch_id: Mapped[int | None] = mapped_column(
        Integer,
        ForeignKey("branches.id", ondelete="SET NULL"),
        nullable=True,
        index=True,
    )

    # Relationships
    role: Mapped[Role] = relationship("Role", back_populates="user_roles")
    user: Mapped[UserAccount] = relationship(
        "UserAccount",
        foreign_keys=[user_id],
        back_populates="user_roles",
    )
    assigner: Mapped[UserAccount | None] = relationship(
        "UserAccount",
        foreign_keys=[assigned_by],
        back_populates="assigned_roles_by_me",
    )
    branch: Mapped[Branch | None] = relationship("Branch", back_populates="user_roles")


class UserSession(Base):
    """Stores active and past login sessions on the server so we can log users out immediately."""

    __tablename__ = "user_sessions"
    __table_args__ = (
        # Safety rule: an active session has no revoked_at date; a logged-out or revoked session must have one.
        CheckConstraint(
            "(is_active = true AND revoked_at IS NULL) OR (is_active = false AND revoked_at IS NOT NULL)",
            name="active_revoked_state",
        ),
    )

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    # We only save the SHA-256 hash of the token, never the real token string, to keep sessions safe.
    token_hash: Mapped[str] = mapped_column(String(64), unique=True, nullable=False, index=True)
    # Who owns this session.
    user_id: Mapped[int] = mapped_column(
        Integer,
        ForeignKey("user_accounts.id", ondelete="CASCADE"),
        nullable=False,
        index=True,
    )
    # Which role the staff member logged in with.
    role_id: Mapped[int] = mapped_column(
        Integer,
        ForeignKey("roles.id", ondelete="RESTRICT"),
        nullable=False,
        index=True,
    )
    # Which branch this session belongs to (can be NULL for global Admin accounts).
    branch_id: Mapped[int | None] = mapped_column(
        Integer,
        ForeignKey("branches.id", ondelete="SET NULL"),
        nullable=True,
        index=True,
    )
    # True while logged in; becomes False on logout, role change, branch change, or account deactivation.
    is_active: Mapped[bool] = mapped_column(
        Boolean,
        nullable=False,
        default=True,
        server_default=text("true"),
    )
    # When the user logged in.
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False,
        server_default=func.now(),
    )
    # Updated when the user makes requests; also used to show "Last Activity" in the Admin directory.
    last_activity_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False,
        server_default=func.now(),
    )
    # When this session automatically expires.
    expires_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False,
    )
    # When the session was ended (NULL while the session is still active).
    revoked_at: Mapped[datetime | None] = mapped_column(
        DateTime(timezone=True),
        nullable=True,
    )
    # Short note explaining why the session ended (e.g., LOGOUT, ROLE_CHANGED, ACCOUNT_DEACTIVATED).
    revoked_reason: Mapped[str | None] = mapped_column(
        String(50),
        nullable=True,
    )

    # Links back to the user, role, and branch records.
    user: Mapped[UserAccount] = relationship("UserAccount", back_populates="sessions")
    role: Mapped[Role] = relationship("Role")
    branch: Mapped[Branch | None] = relationship("Branch")
