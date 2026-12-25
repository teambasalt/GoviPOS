"""merge login and products migrations

Revision ID: f2dc63ee3abc
Revises: 1cdc9b3b6bf5, 0002_create_products
Create Date: 2026-12-24 19:48:37.944287
"""

from __future__ import annotations

from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


# revision identifiers, used by Alembic.
revision: str = 'f2dc63ee3abc'
down_revision: Union[str, Sequence[str], None] = ('1cdc9b3b6bf5', '0002_create_products')
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    """Apply schema changes."""
    pass


def downgrade() -> None:
    """Revert schema changes."""
    pass
