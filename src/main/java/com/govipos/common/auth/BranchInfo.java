package com.govipos.common.auth;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Immutable store branch summary embedded inside authenticated session responses
 * ({@code SessionBranchResponse} from FastAPI).
 */
public record BranchInfo(
        @JsonProperty("id") int id,
        @JsonProperty("branch_code") String branchCode,
        @JsonProperty("branch_name") String branchName,
        @JsonProperty("province") String province,
        @JsonProperty("status") String status
) {

    public static final String ACTIVE_STATUS = "ACTIVE";

    @JsonCreator
    public BranchInfo {
        branchCode = branchCode == null ? "" : branchCode.trim();
        branchName = branchName == null ? "" : branchName.trim();
        province = province == null ? "" : province.trim();
        status = status == null ? "" : status.trim();
    }

    /**
     * Returns {@code true} only when the assigned store branch is currently {@code ACTIVE}.
     */
    public boolean isActive() {
        return ACTIVE_STATUS.equalsIgnoreCase(status);
    }

    /**
     * Returns a user-friendly label for UI headers and badges.
     */
    public String displayLabel() {
        if (!branchName.isEmpty()) {
            return branchName;
        }
        return branchCode;
    }
}
