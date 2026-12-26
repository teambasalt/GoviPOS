"""GoviPOS unified SQLAlchemy ORM models package.

Exports all database models in one place so routes, seeders, tests, and Alembic
can import them easily from `app.models`.
"""

# Auth, RBAC, Staff ID sequence, and server-side session models
from app.models.auth import (
    STAFF_ID_SEQ,
    Permission,
    Role,
    RolePermission,
    UserAccount,
    UserRole,
    UserSession,
    UserStatus,
)
# Shared branch models
from app.models.branch import Branch, BranchStatus
# Inventory catalog and GRN stock models
from app.models.product import Batch, Category, Grn, Product, StockMovement
from app.models.supplier import Supplier

# Public list of models exposed when importing from `app.models`
__all__ = [
    "STAFF_ID_SEQ",
    "Batch",
    "Branch",
    "BranchStatus",
    "Category",
    "Grn",
    "Permission",
    "Product",
    "Role",
    "RolePermission",
    "StockMovement",
    "Supplier",
    "UserAccount",
    "UserRole",
    "UserSession",
    "UserStatus",
]