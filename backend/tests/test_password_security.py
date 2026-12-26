"""Automated unit tests for reusable Argon2id password hashing and verification."""

from __future__ import annotations

import pytest

from app.core.security import (
    hash_password,
    needs_rehash,
    verify_dummy_password,
    verify_password,
)


def test_hash_password_produces_salted_argon2id_hashes() -> None:
    """Hashing the same password twice should produce distinct Argon2id PHC strings."""
    first_hash = hash_password("TempPass#2026")
    second_hash = hash_password("TempPass#2026")

    assert first_hash.startswith("$argon2id$")
    assert second_hash.startswith("$argon2id$")
    assert first_hash != second_hash
    assert "TempPass#2026" not in first_hash
    assert len(first_hash) <= 255


def test_verify_password_accepts_matching_password_and_rejects_wrong_password() -> None:
    """verify_password should return True only for the exact matching password."""
    stored_hash = hash_password("GoviPos!Staff01")

    assert verify_password("GoviPos!Staff01", stored_hash) is True
    assert verify_password("govipos!staff01", stored_hash) is False
    assert verify_password("WrongPassword", stored_hash) is False
    assert verify_password("", stored_hash) is False


def test_hash_password_rejects_empty_or_non_string_input() -> None:
    """Empty or non-string passwords must raise ValueError."""
    with pytest.raises(ValueError, match="Password must be a non-empty string."):
        hash_password("")

    with pytest.raises(ValueError, match="Password must be a non-empty string."):
        hash_password(None)  # type: ignore[arg-type]


def test_verify_password_handles_malformed_hashes_safely() -> None:
    """Malformed or plain-text stored hashes should return False without raising."""
    assert verify_password("secret123", "") is False
    assert verify_password("secret123", "not-a-valid-argon2-hash") is False
    assert verify_password("secret123", "secret123") is False
    assert verify_dummy_password("anything") is False


def test_needs_rehash_false_for_fresh_hash_and_safe_for_invalid_hash() -> None:
    """Fresh hashes should not need rehashing; invalid hashes should safely return False."""
    fresh_hash = hash_password("FreshPass#1")
    assert needs_rehash(fresh_hash) is False
    assert needs_rehash("invalid-hash") is False
