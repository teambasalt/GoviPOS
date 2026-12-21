"""merge suppliers and login migrations

Revision ID: 1cdc9b3b6bf5
Revises: 0001_create_suppliers, d1c96f34beae
Create Date: 2026-12-21 13:10:56.675545
"""

from __future__ import annotations

from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


# revision identifiers, used by Alembic.
revision: str = '1cdc9b3b6bf5'
down_revision: Union[str, Sequence[str], None] = ('0001_create_suppliers', 'd1c96f34beae')
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    """Apply schema changes."""
    pass


def downgrade() -> None:
    """Revert schema changes."""
    pass
