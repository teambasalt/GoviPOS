"""merge login and grn migrations

Revision ID: 8a4e91c2b7d0
Revises: f2dc63ee3abc, 0003_create_grn_tables
Create Date: 2026-12-27 01:18:00.000000
"""

from __future__ import annotations

from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


# Alembic revision identifiers.
# This merge file joins the two separate migration heads (login/products and GRN)
# back into a single timeline without changing any existing database tables.
revision: str = "8a4e91c2b7d0"
down_revision: Union[str, Sequence[str], None] = ("f2dc63ee3abc", "0003_create_grn_tables")
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    """Nothing to change in the database; this only combines the two migration branches."""
    pass


def downgrade() -> None:
    """Step back to the two previous migration heads."""
    pass
