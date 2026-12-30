package com.govipos.admin.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Immutable store branch option used in Staff Registration and Assign Role dropdowns.
 * Matches the future FastAPI {@code GET /branches} payload without duplicating {@code BranchInfo}.
 */
public record BranchOption(
        @JsonProperty("id") int id,
        @JsonProperty("branch_code") String branchCode,
        @JsonProperty("branch_name") String branchName,
        @JsonProperty("province") String province,
        @JsonProperty("status") String status
) {

    public static final String ACTIVE_STATUS = "ACTIVE";

    @JsonCreator
    public BranchOption {
        branchCode = branchCode == null ? "" : branchCode.trim();
        branchName = branchName == null ? "" : branchName.trim();
        province = province == null ? "" : province.trim();
        status = status == null ? "" : status.trim();
    }

    public boolean isActive() {
        return ACTIVE_STATUS.equalsIgnoreCase(status);
    }

    public String displayLabel() {
        if (!branchName.isEmpty()) {
            return branchName;
        }
        return branchCode;
    }

    @Override
    public String toString() {
        return displayLabel();
    }
}
