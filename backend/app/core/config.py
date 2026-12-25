"""Centralized environment configuration for GoviPOS PostgreSQL databases.

Loads variables from `backend/.env` or the repository root `.env` file (both git-ignored)
so all backend modules, FastAPI routes, tests, and Alembic migrations share one config source.
"""

from __future__ import annotations

import os
from pathlib import Path
from dotenv import load_dotenv

BACKEND_DIR = Path(__file__).resolve().parents[2]
REPO_ROOT = BACKEND_DIR.parent

for env_candidate in (BACKEND_DIR / ".env", REPO_ROOT / ".env"):
    if env_candidate.exists():
        load_dotenv(dotenv_path=env_candidate)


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
