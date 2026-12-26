"""Shared Branch ORM model (`branches` table).

This is a shared domain table referenced by Login/RBAC (`user_accounts`, `user_roles`)
and future Branch Manager, Cashier, Inventory, and POS Terminal modules.
Inform the team before modifying columns or constraints on this table.
"""

from __future__ import annotations

import enum
from datetime import datetime
from typing import TYPE_CHECKING

from sqlalchemy import DateTime, Enum, ForeignKey, Integer, String, func
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.db.base import Base

if TYPE_CHECKING:
    from app.models.auth import UserAccount, UserRole


class BranchStatus(str, enum.Enum):
    """Operational lifecycle status of a GoviPOS branch."""

    ACTIVE = "ACTIVE"
    DEACTIVATED = "DEACTIVATED"


class Branch(Base):
    """Physical GoviPOS agricultural retail branch."""

    __tablename__ = "branches"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    # Circular nullable FK to user_accounts.id; use_alter=True lets Alembic emit a
    # separate ALTER TABLE constraint after both tables are created.
    manager_id: Mapped[int | None] = mapped_column(
        Integer,
        ForeignKey(
            "user_accounts.id",
            name="fk_branches_manager_id_user_accounts",
            use_alter=True,
            ondelete="SET NULL",
        ),
        unique=True,
        nullable=True,
    )
    branch_code: Mapped[str] = mapped_column(String(50), unique=True, nullable=False, index=True)
    branch_name: Mapped[str] = mapped_column(String(150), nullable=False)
    province: Mapped[str] = mapped_column(String(100), nullable=False)
    street_address: Mapped[str] = mapped_column(String(255), nullable=False)
    phone: Mapped[str] = mapped_column(String(30), nullable=False)
    status: Mapped[BranchStatus] = mapped_column(
        Enum(BranchStatus, name="branch_status_enum"),
        nullable=False,
        default=BranchStatus.ACTIVE,
        server_default=BranchStatus.ACTIVE.value,
    )
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False,
        server_default=func.now(),
    )

    # Relationships
    manager: Mapped[UserAccount | None] = relationship(
        "UserAccount",
        foreign_keys=[manager_id],
        back_populates="managed_branch",
        uselist=False,
    )
    staff_accounts: Mapped[list[UserAccount]] = relationship(
        "UserAccount",
        foreign_keys="UserAccount.branch_id",
        back_populates="branch",
    )
    user_roles: Mapped[list[UserRole]] = relationship(
        "UserRole",
        back_populates="branch",
    )
