package com.govipos.admin.infrastructure.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.type.TypeReference;
import com.govipos.admin.domain.model.BranchOption;
import com.govipos.admin.domain.model.RegistrationOutcome;
import com.govipos.admin.domain.model.StaffRegistrationDraft;
import com.govipos.admin.domain.model.StaffStatus;
import com.govipos.admin.domain.model.StaffSummary;
import com.govipos.common.api.BackendApiClient;
import com.govipos.login.domain.model.RoleOption;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Live REST API adapter for Admin Staff Registration reusing {@link BackendApiClient}
 * (Bearer token injection, timeout handling, and FastAPI error detail parsing).
 */
public class AdminStaffApiClient {

    private final BackendApiClient apiClient;

    public AdminStaffApiClient(BackendApiClient apiClient) {
        this.apiClient = Objects.requireNonNull(apiClient, "apiClient must not be null");
    }

    /**
     * Loads available staff roles from {@code GET /auth/roles}.
     */
    public CompletableFuture<List<RoleOption>> loadRolesAsync() {
        return apiClient.fetchRolesAsync();
    }

    /**
     * Loads active store branches from {@code GET /admin/branches?active_only=true}.
     */
    public CompletableFuture<List<BranchOption>> loadActiveBranchesAsync() {
        return apiClient.getAsync(
                "/admin/branches?active_only=true",
                new TypeReference<List<BranchOption>>() {}
        ).thenApply(branches -> branches == null ? List.of() : List.copyOf(branches));
    }

    /**
     * Submits a validated staff registration payload to {@code POST /admin/staff}.
     */
    public CompletableFuture<RegistrationOutcome> registerStaffAsync(StaffRegistrationDraft draft) {
        Objects.requireNonNull(draft, "draft must not be null");
        String roleCode = draft.role() != null ? draft.role().code() : "";
        Integer branchId = draft.branch() != null ? draft.branch().id() : null;

        StaffRegisterPayload payload = new StaffRegisterPayload(
                roleCode,
                draft.normalizedFullName(),
                draft.normalizedEmail(),
                branchId,
                draft.password()
        );

        return apiClient.postAsync("/admin/staff", payload, StaffRegisterApiResponse.class)
                .thenApply(AdminStaffApiClient::toOutcome);
    }

    private static RegistrationOutcome toOutcome(StaffRegisterApiResponse response) {
        StaffSummary summary = new StaffSummary(
                response.staffId(),
                response.fullName(),
                response.email(),
                response.roleCode(),
                response.roleName(),
                response.branch(),
                parseStatus(response.accountStatus()),
                "Registered just now"
        );
        String msg = (response.message() == null || response.message().isBlank())
                ? "Staff account " + summary.staffId() + " registered successfully."
                : response.message();
        return new RegistrationOutcome(summary, msg);
    }

    private static StaffStatus parseStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return StaffStatus.ACTIVE;
        }
        try {
            return StaffStatus.valueOf(rawStatus.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return StaffStatus.ACTIVE;
        }
    }

    private record StaffRegisterPayload(
            @JsonProperty("role_code") String roleCode,
            @JsonProperty("full_name") String fullName,
            @JsonProperty("email") String email,
            @JsonProperty("branch_id") Integer branchId,
            @JsonProperty("password") String password
    ) {}

    private record StaffRegisterApiResponse(
            @JsonProperty("staff_id") String staffId,
            @JsonProperty("full_name") String fullName,
            @JsonProperty("email") String email,
            @JsonProperty("account_status") String accountStatus,
            @JsonProperty("role_code") String roleCode,
            @JsonProperty("role_name") String roleName,
            @JsonProperty("branch") BranchOption branch,
            @JsonProperty("message") String message
    ) {}
}
