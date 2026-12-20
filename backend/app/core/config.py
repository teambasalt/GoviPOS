"""Centralized environment configuration for GoviPOS PostgreSQL databases.

Loads variables from the repository root `.env` file (git-ignored) so all
backend modules and Alembic migrations share a single configuration source.
"""

from __future__ import annotations

import os
from pathlib import Path
from dotenv import load_dotenv

# Resolve repository root (`C:\Projects\GoviPOS`) relative to `backend/app/core/config.py`
REPO_ROOT = Path(__file__).resolve().parents[3]
ENV_FILE = REPO_ROOT / ".env"

if ENV_FILE.exists():
    load_dotenv(dotenv_path=ENV_FILE)


def get_database_url(target: str = "dev") -> str:
    """Return the SQLAlchemy PostgreSQL URL for the requested environment.

    Args:
        target: Either ``"dev"`` (default, ``govipos_dev``) or ``"test"`` (``govipos_test``).

    Raises:
        RuntimeError: If the required environment variable is not configured.
    """
    env_var = "TEST_DATABASE_URL" if target.lower() == "test" else "DATABASE_URL"
    url = os.getenv(env_var, "").strip()
    if not url:
        raise RuntimeError(
            f"Missing required environment variable '{env_var}'. "
            f"Copy '.env.example' to '.env' in '{REPO_ROOT}' and configure your local PostgreSQL credentials."
        )
    return url
