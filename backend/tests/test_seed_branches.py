"""Automated tests for Phase 02 Subtask 2.3.2 — idempotent branch seeding (seed_branches.py)."""

from __future__ import annotations

import pytest
from sqlalchemy import select, text

from app.db.base import Base
from app.db.seed_branches import (
    DEFAULT_BRANCHES,
    BranchSeedSpec,
    main as seed_branches_cli_main,
    seed_branches,
    validate_branch_seed_spec,
)
from app.db.session import create_db_engine, create_session_factory
from app.models.branch import Branch, BranchStatus

test_engine = create_db_engine("test")
TestingSessionLocal = create_session_factory("test")


@pytest.fixture(autouse=True)
def clean_branches_table():
    """Reset the branches table cleanly in govipos_test around each test."""
    Base.metadata.create_all(bind=test_engine)
    with test_engine.begin() as conn:
        conn.execute(text("TRUNCATE TABLE branches RESTART IDENTITY CASCADE"))
    yield
    with test_engine.begin() as conn:
        conn.execute(text("TRUNCATE TABLE branches RESTART IDENTITY CASCADE"))


def test_seed_branches_inserts_all_default_active_branches() -> None:
    """Seeding an empty branches table must insert all 5 canonical Sri Lankan branches."""
    with TestingSessionLocal() as session:
        result = seed_branches(session)
        rows = session.scalars(select(Branch).order_by(Branch.id)).all()

    assert result.inserted == len(DEFAULT_BRANCHES)
    assert result.skipped == 0
    assert result.total == len(DEFAULT_BRANCHES)
    assert [row.branch_code for row in rows] == [spec.branch_code for spec in DEFAULT_BRANCHES]
    assert all(row.status == BranchStatus.ACTIVE for row in rows)
    assert all(row.manager_id is None for row in rows)


def test_seed_branches_is_idempotent_and_prevents_duplicates() -> None:
    """Re-running seed_branches must skip all existing branches without changing their IDs."""
    with TestingSessionLocal() as session:
        first = seed_branches(session)
        first_ids = {b.branch_code: b.id for b in session.scalars(select(Branch)).all()}

        second = seed_branches(session)
        second_ids = {b.branch_code: b.id for b in session.scalars(select(Branch)).all()}

    assert first.inserted == 5
    assert second.inserted == 0
    assert second.skipped == 5
    assert second.total == 5
    assert second_ids == first_ids


def test_seed_branches_preserves_existing_branch_edits_and_custom_branches() -> None:
    """Existing branch customizations (status, address, phone) and extra branches must not be overwritten."""
    with TestingSessionLocal() as session:
        # Pre-insert an edited/deactivated Dambulla branch plus an extra custom Galle branch.
        edited_dambulla = Branch(
            branch_code="BR-DAM-02",
            branch_name="Dambulla Regional Hub",
            province="Central",
            street_address="Updated Custom Street 99, Dambulla",
            phone="0669998877",
            status=BranchStatus.DEACTIVATED,
        )
        custom_galle = Branch(
            branch_code="BR-GAL-99",
            branch_name="Galle #99",
            province="Southern",
            street_address="No. 10, Wakwella Road, Galle",
            phone="0912233445",
            status=BranchStatus.ACTIVE,
        )
        session.add_all([edited_dambulla, custom_galle])
        session.commit()

        result = seed_branches(session)

        reloaded_dambulla = session.scalar(
            select(Branch).where(Branch.branch_code == "BR-DAM-02")
        )
        reloaded_galle = session.scalar(
            select(Branch).where(Branch.branch_code == "BR-GAL-99")
        )

    assert result.inserted == 4
    assert result.skipped == 1
    assert result.total == 6
    assert reloaded_dambulla is not None
    assert reloaded_dambulla.branch_name == "Dambulla Regional Hub"
    assert reloaded_dambulla.street_address == "Updated Custom Street 99, Dambulla"
    assert reloaded_dambulla.status == BranchStatus.DEACTIVATED
    assert reloaded_galle is not None


def test_seed_branches_skips_case_insensitive_existing_branch_code() -> None:
    """Lowercase existing branch codes (e.g., br-pil-01) must also be skipped without duplicating."""
    with TestingSessionLocal() as session:
        session.add(
            Branch(
                branch_code="br-pil-01",
                branch_name="Piliyandala Lowercase",
                province="Western",
                street_address="No. 1, Piliyandala",
                phone="0112614400",
                status=BranchStatus.ACTIVE,
            )
        )
        session.commit()

        result = seed_branches(session)

    assert result.inserted == 4
    assert result.skipped == 1
    assert result.total == 5


@pytest.mark.parametrize(
    "invalid_spec",
    [
        BranchSeedSpec("", "Piliyandala #01", "Western", "Addr", "0112614400"),
        BranchSeedSpec("BADCODE", "Piliyandala #01", "Western", "Addr", "0112614400"),
        BranchSeedSpec("BR-PIL-01", "   ", "Western", "Addr", "0112614400"),
        BranchSeedSpec("BR-PIL-01", "Piliyandala #01", "", "Addr", "0112614400"),
        BranchSeedSpec("BR-PIL-01", "Piliyandala #01", "Western", "", "0112614400"),
        BranchSeedSpec("BR-PIL-01", "Piliyandala #01", "Western", "Addr", "12345"),
    ],
)
def test_validate_branch_seed_spec_rejects_invalid_fields(
    invalid_spec: BranchSeedSpec,
) -> None:
    """Invalid branch code, empty required fields, or invalid phone numbers must raise ValueError."""
    with pytest.raises(ValueError):
        validate_branch_seed_spec(invalid_spec)


def test_seed_branches_cli_runs_cleanly_for_test_target(capsys) -> None:
    """CLI entrypoint python -m app.db.seed_branches --target test should exit 0 and print summary."""
    exit_code = seed_branches_cli_main(["--target", "test"])
    captured = capsys.readouterr()

    assert exit_code == 0
    assert "[govipos_test] Branch seeding complete: 5 inserted, 0 already present, 5 total." in captured.out
