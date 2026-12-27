"""Automated tests for Phase 02 Subtask 2.3.1 — RBAC permissions and role-permission seeding."""

from __future__ import annotations

import pytest
from sqlalchemy import select, text

from app.db.base import Base
from app.db.seed_permissions import (
    DEFAULT_PERMISSIONS,
    ROLE_PERMISSION_MATRIX,
    PermissionSeedSpec,
    get_permissions_for_role,
    main as seed_permissions_cli_main,
    seed_permissions,
    validate_permission_seed_spec,
)
from app.db.session import create_db_engine, create_session_factory
from app.models.auth import Permission, Role, RolePermission

test_engine = create_db_engine("test")
TestingSessionLocal = create_session_factory("test")


@pytest.fixture(autouse=True)
def clean_rbac_tables():
    """Reset role_permissions, permissions, and roles cleanly in govipos_test around each test."""
    Base.metadata.create_all(bind=test_engine)
    with test_engine.begin() as conn:
        conn.execute(
            text("TRUNCATE TABLE role_permissions, permissions, roles RESTART IDENTITY CASCADE")
        )
    yield
    with test_engine.begin() as conn:
        conn.execute(
            text("TRUNCATE TABLE role_permissions, permissions, roles RESTART IDENTITY CASCADE")
        )


def test_seed_permissions_seeds_roles_permissions_and_exact_matrix_from_empty_db() -> None:
    """Seeding an empty DB must create 4 roles, 26 permissions, and exact least-privilege mappings."""
    expected_mapping_count = sum(len(codes) for codes in ROLE_PERMISSION_MATRIX.values())

    with TestingSessionLocal() as session:
        result = seed_permissions(session)

        assert result.roles_inserted == 4
        assert result.permissions_inserted == 26
        assert result.permissions_skipped == 0
        assert result.permissions_total == 26
        assert result.mappings_inserted == expected_mapping_count
        assert result.mappings_skipped == 0
        assert result.mappings_total == expected_mapping_count

        for role_code, expected_codes in ROLE_PERMISSION_MATRIX.items():
            actual_codes = get_permissions_for_role(session, role_code)
            assert actual_codes == set(expected_codes)

        # Verify least-privilege boundaries across roles.
        admin_perms = get_permissions_for_role(session, "ADMIN")
        cashier_perms = get_permissions_for_role(session, "CASHIER")
        branch_mgr_perms = get_permissions_for_role(session, "BRANCH_MANAGER")
        inventory_perms = get_permissions_for_role(session, "INVENTORY_MANAGER")

        assert "STAFF_REGISTER" in admin_perms
        assert "POS_CHECKOUT_EXECUTE" not in admin_perms
        assert "CATALOG_PRODUCT_CREATE" not in admin_perms

        assert "POS_CHECKOUT_EXECUTE" in cashier_perms
        assert "STAFF_REGISTER" not in cashier_perms
        assert "SCHEME_MANAGE" not in cashier_perms

        assert "SCHEME_MANAGE" in branch_mgr_perms
        assert "STAFF_ASSIGN_ROLE" not in branch_mgr_perms

        assert "CATALOG_PRODUCT_CREATE" in inventory_perms
        assert "SUPPLIER_CREATE" in inventory_perms
        assert "STAFF_VIEW" not in inventory_perms


def test_seed_permissions_is_idempotent_on_repeat_runs() -> None:
    """Re-running seed_permissions must insert zero duplicates and keep permission IDs stable."""
    with TestingSessionLocal() as session:
        first = seed_permissions(session)
        first_perm_ids = {
            p.code: p.id for p in session.scalars(select(Permission)).all()
        }

        second = seed_permissions(session)
        second_perm_ids = {
            p.code: p.id for p in session.scalars(select(Permission)).all()
        }

    assert first.permissions_inserted == 26
    assert second.roles_inserted == 0
    assert second.permissions_inserted == 0
    assert second.permissions_skipped == 26
    assert second.mappings_inserted == 0
    assert second.mappings_skipped == 33
    assert second.mappings_total == 33
    assert second_perm_ids == first_perm_ids


def test_seed_permissions_preserves_existing_records_and_inserts_only_missing_items() -> None:
    """Existing permission descriptions and role mappings must remain intact on partial seeding."""
    with TestingSessionLocal() as session:
        admin_role = Role(code="ADMIN", name="Admin")
        custom_perm = Permission(
            code="STAFF_VIEW",
            description="Custom preserved description for staff directory viewing.",
        )
        session.add_all([admin_role, custom_perm])
        session.flush()
        session.add(RolePermission(permission_id=custom_perm.id, role_id=admin_role.id))
        session.commit()

        result = seed_permissions(session)

        reloaded_perm = session.scalar(
            select(Permission).where(Permission.code == "STAFF_VIEW")
        )

    assert result.roles_inserted == 3
    assert result.permissions_inserted == len(DEFAULT_PERMISSIONS) - 1
    assert result.permissions_skipped == 1
    assert result.mappings_inserted == 32
    assert result.mappings_skipped == 1
    assert reloaded_perm is not None
    assert (
        reloaded_perm.description
        == "Custom preserved description for staff directory viewing."
    )


@pytest.mark.parametrize(
    "bad_spec",
    [
        PermissionSeedSpec("", "Valid description"),
        PermissionSeedSpec("123_STARTS_WITH_DIGIT", "Valid description"),
        PermissionSeedSpec("HAS-HYPHEN", "Valid description"),
        PermissionSeedSpec("VALID_CODE", "   "),
        PermissionSeedSpec("VALID_CODE", "x" * 256),
    ],
)
def test_validate_permission_seed_spec_rejects_invalid_inputs(
    bad_spec: PermissionSeedSpec,
) -> None:
    """Invalid permission code formats or descriptions must raise ValueError."""
    with pytest.raises(ValueError):
        validate_permission_seed_spec(bad_spec)


def test_seed_permissions_rejects_unknown_role_or_undefined_permission_in_matrix() -> None:
    """Matrix entries referencing non-existent roles or undefined permission codes must fail early."""
    sample_perms = (PermissionSeedSpec("STAFF_VIEW", "View staff"),)

    with TestingSessionLocal() as session:
        with pytest.raises(ValueError, match="Unknown role code"):
            seed_permissions(
                session,
                permissions=sample_perms,
                role_matrix={"SUPER_ROOT": ("STAFF_VIEW",)},
            )

        with pytest.raises(ValueError, match="undefined permission"):
            seed_permissions(
                session,
                permissions=sample_perms,
                role_matrix={"ADMIN": ("MISSING_PERM_CODE",)},
            )


def test_seed_permissions_cli_runs_cleanly_for_test_target(capsys) -> None:
    """CLI entrypoint python -m app.db.seed_permissions --target test should exit 0 and print summary."""
    exit_code = seed_permissions_cli_main(["--target", "test"])
    captured = capsys.readouterr()

    assert exit_code == 0
    assert "[govipos_test] Permission seeding complete:" in captured.out
    assert "26 permissions inserted" in captured.out
    assert "33 role mappings inserted" in captured.out
