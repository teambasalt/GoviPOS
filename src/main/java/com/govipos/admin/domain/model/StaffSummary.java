package com.govipos.admin.domain.model;

import java.util.Locale;

/**
 * Immutable staff directory entry displayed in the Staff Role &amp; Access Management screen.
 */
public record StaffSummary(
        String staffId,
        String fullName,
        String email,
        String roleCode,
        String roleName,
        BranchOption branch,
        StaffStatus status,
        String lastActivityLabel
) {

    public StaffSummary {
        staffId = staffId == null ? "" : staffId.trim().toUpperCase(Locale.ROOT);
        fullName = fullName == null ? "" : fullName.trim();
        email = email == null ? "" : email.trim();
        roleCode = roleCode == null ? "" : roleCode.trim().toUpperCase(Locale.ROOT);
        roleName = roleName == null ? "" : roleName.trim();
        status = status == null ? StaffStatus.ACTIVE : status;
        lastActivityLabel = (lastActivityLabel == null || lastActivityLabel.isBlank())
                ? "Never signed in"
                : lastActivityLabel.trim();
    }

    public String branchDisplayLabel() {
        if (branch != null) {
            return branch.displayLabel();
        }
        if ("ADMIN".equalsIgnoreCase(roleCode)) {
            return "All Branches";
        }
        return "Unassigned";
    }

    public String initials() {
        if (fullName.isEmpty()) {
            return staffId.isEmpty() ? "?" : staffId.substring(0, Math.min(2, staffId.length()));
        }
        String[] parts = fullName.split("\\s+");
        if (parts.length == 1) {
            String single = parts[0].toUpperCase(Locale.ROOT);
            return single.substring(0, Math.min(2, single.length()));
        }
        return "" + Character.toUpperCase(parts[0].charAt(0))
                + Character.toUpperCase(parts[parts.length - 1].charAt(0));
    }

    /**
     * Returns {@code true} when this staff row matches a case-insensitive search by name,
     * Staff ID, email, role, or branch.
     */
    public boolean matchesQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return true;
        }
        String needle = rawQuery.trim().toLowerCase(Locale.ROOT);
        return fullName.toLowerCase(Locale.ROOT).contains(needle)
                || staffId.toLowerCase(Locale.ROOT).contains(needle)
                || email.toLowerCase(Locale.ROOT).contains(needle)
                || branchDisplayLabel().toLowerCase(Locale.ROOT).contains(needle)
                || (branch != null && branch.branchCode().toLowerCase(Locale.ROOT).contains(needle))
                || roleName.toLowerCase(Locale.ROOT).contains(needle);
    }

    public String dropdownLabel() {
        return fullName + " (" + staffId + ")";
    }

    @Override
    public String toString() {
        return dropdownLabel();
    }
}
