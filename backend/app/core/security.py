"""Reusable Argon2id password hashing and verification utilities for GoviPOS.

Designed for shared use across Staff Login credential verification and future
Admin Module staff account registration and password management.
"""

from __future__ import annotations

from argon2 import PasswordHasher, Type
from argon2.exceptions import InvalidHashError, VerificationError, VerifyMismatchError

# OWASP-recommended Argon2id configuration (fits well within user_accounts.password_hash VARCHAR(255)).
_PASSWORD_HASHER = PasswordHasher(
    time_cost=3,
    memory_cost=65536,
    parallelism=4,
    hash_len=32,
    salt_len=16,
    type=Type.ID,
)

# Pre-computed dummy hash used during login lookup when a Staff ID does not exist,
# keeping verification response timing consistent to prevent Staff ID enumeration.
_DUMMY_PASSWORD_HASH = _PASSWORD_HASHER.hash("govipos-dummy-timing-guard")


def hash_password(plain_password: str) -> str:
    """Hash a plain-text password using Argon2id with a fresh random salt.

    Args:
        plain_password: The raw user password to hash.

    Returns:
        An encoded Argon2id PHC hash string suitable for database storage.

    Raises:
        ValueError: If ``plain_password`` is not a non-empty string.
    """
    if not isinstance(plain_password, str) or not plain_password:
        raise ValueError("Password must be a non-empty string.")
    return _PASSWORD_HASHER.hash(plain_password)


def verify_password(plain_password: str, password_hash: str) -> bool:
    """Verify a plain-text password against a stored Argon2id hash.

    Returns ``False`` safely on mismatch, empty inputs, or malformed hashes without
    raising exceptions or leaking hash metadata.
    """
    if (
        not isinstance(plain_password, str)
        or not plain_password
        or not isinstance(password_hash, str)
        or not password_hash
    ):
        return False

    try:
        return _PASSWORD_HASHER.verify(password_hash, plain_password)
    except (VerifyMismatchError, VerificationError, InvalidHashError):
        return False


def verify_dummy_password(plain_password: str) -> bool:
    """Execute a dummy Argon2id check when a Staff ID is not found."""
    return verify_password(plain_password or "dummy", _DUMMY_PASSWORD_HASH)


def needs_rehash(password_hash: str) -> bool:
    """Return True if a stored Argon2id hash should be upgraded to current parameters."""
    if not isinstance(password_hash, str) or not password_hash:
        return False
    try:
        return _PASSWORD_HASHER.check_needs_rehash(password_hash)
    except InvalidHashError:
        return False
