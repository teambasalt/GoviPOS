"""Login and Role-Based Access Control (RBAC) ORM models.

Defines the five core authentication and authorization tables from the GoviPOS ER diagram:
- ``roles``
- ``permissions``
- ``role_permissions``
- ``user_accounts``
- ``user_roles``
"""

from __future__ import annotations

import enum
from datetime import datetime
from typing import TYPE_CHECKING

from sqlalchemy import Boolean, DateTime, Enum, ForeignKey, Integer, String, func, text
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.db.base import Base

if TYPE_CHECKING:
    from app.models.branch import Branch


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


class UserRole(Base):
    """Role assignment linking a staff account to a role (optionally scoped to a branch)."""

    __tablename__ = "user_roles"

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
