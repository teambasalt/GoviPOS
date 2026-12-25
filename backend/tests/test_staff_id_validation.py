"""Automated unit tests for Function 02 — Backend Staff ID Input Validation."""

from __future__ import annotations

import pytest
from pydantic import ValidationError

from app.schemas import MAX_STAFF_ID_LENGTH, StaffIdInput, validate_staff_id_value


@pytest.mark.parametrize(
    ("raw_value", "expected"),
    [
        ("EMP-12345", "EMP-12345"),
        ("  emp-84021  ", "EMP-84021"),
        ("\tEmp-00001\n", "EMP-00001"),
    ],
)
def test_accepts_and_normalizes_valid_staff_ids(raw_value: str, expected: str) -> None:
    """Valid Staff IDs should be trimmed and normalized to uppercase EMP-XXXXX format."""
    assert validate_staff_id_value(raw_value) == expected
    model = StaffIdInput(staff_id=raw_value)
    assert model.staff_id == expected


@pytest.mark.parametrize("raw_value", [None, "", "   ", "\t\n"])
def test_rejects_empty_or_whitespace_only_staff_ids(raw_value: object) -> None:
    """Empty, None, or whitespace-only Staff IDs should fail with a clear prompt."""
    with pytest.raises(ValidationError, match="Please enter your Staff ID."):
        StaffIdInput(staff_id=raw_value)  # type: ignore[arg-type]


@pytest.mark.parametrize(
    "raw_value",
    ["EMP 12345", "EMP- 12345", "EMP-\t12345", "EMP-12 345"],
)
def test_rejects_internal_whitespace_in_staff_id(raw_value: str) -> None:
    """Staff IDs containing spaces or tabs inside the value should be rejected."""
    with pytest.raises(ValidationError, match="Staff ID cannot contain spaces."):
        StaffIdInput(staff_id=raw_value)


def test_rejects_staff_id_exceeding_max_length() -> None:
    """Staff IDs longer than the 50-character database limit should be rejected."""
    over_limit = "EMP-" + "1" * (MAX_STAFF_ID_LENGTH - 3)
    assert len(over_limit) == 51

    with pytest.raises(ValidationError, match="Staff ID must be 50 characters or fewer."):
        StaffIdInput(staff_id=over_limit)


@pytest.mark.parametrize(
    "raw_value",
    [
        "EMP-1234",
        "EMP-123456",
        "EMP12345",
        "USR-12345",
        "EMP-12A45",
        "EMP-1234!",
        "12345",
        12345,
    ],
)
def test_rejects_invalid_staff_id_format(raw_value: object) -> None:
    """Staff IDs not matching EMP- followed by exactly 5 digits should be rejected."""
    with pytest.raises(ValidationError, match="Staff ID must follow the format EMP-12345."):
        StaffIdInput(staff_id=raw_value)  # type: ignore[arg-type]
