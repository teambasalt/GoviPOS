package com.govipos.common.auth;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.govipos.login.domain.model.StaffRole;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable client-side representation of an authenticated staff session returned by
 * {@code POST /auth/login} or refreshed via {@code GET /auth/me}.
 *
 * <p>The raw Bearer {@code accessToken} is held strictly in memory and is intentionally
 * excluded from {@link #toString()} so tokens are never leaked to console or file logs.
 */
public record AuthenticatedSession(
        @JsonProperty("access_token") String accessToken,
        @JsonProperty("token_type") String tokenType,
        @JsonProperty("staff_id") String staffId,
        @JsonProperty("full_name") String fullName,
        @JsonProperty("email") String email,
        @JsonProperty("account_status") String accountStatus,
        @JsonProperty("role_code") String roleCode,
        @JsonProperty("role_name") String roleName,
        @JsonProperty("branch") BranchInfo branch,
        @JsonProperty("permissions") Set<String> permissionCodes,
        @JsonProperty("dashboard_target") String dashboardTarget,
        @JsonProperty("expires_at") String expiresAtRaw,
        @JsonProperty("message") String message
) {

    public static final String ACTIVE_STATUS = "ACTIVE";
    public static final String DEFAULT_TOKEN_TYPE = "bearer";

    @JsonCreator
    public AuthenticatedSession {
        accessToken = accessToken == null ? null : accessToken.trim();
        tokenType = (tokenType == null || tokenType.isBlank()) ? DEFAULT_TOKEN_TYPE : tokenType.trim();
        staffId = staffId == null ? "" : staffId.trim().toUpperCase(Locale.ROOT);
        fullName = fullName == null ? "" : fullName.trim();
        email = (email == null || email.isBlank()) ? null : email.trim();
        accountStatus = accountStatus == null ? "" : accountStatus.trim().toUpperCase(Locale.ROOT);
        roleCode = roleCode == null ? "" : roleCode.trim().toUpperCase(Locale.ROOT);
        roleName = roleName == null ? "" : roleName.trim();
        permissionCodes = normalizePermissions(permissionCodes);
        dashboardTarget = dashboardTarget == null ? "" : dashboardTarget.trim().toUpperCase(Locale.ROOT);
        expiresAtRaw = (expiresAtRaw == null || expiresAtRaw.isBlank()) ? null : expiresAtRaw.trim();
        message = message == null ? "" : message.trim();
    }

    /**
     * Preserves the existing in-memory Bearer token when refreshing profile data from {@code GET /auth/me}.
     */
    public AuthenticatedSession withAccessToken(String existingAccessToken, String existingTokenType) {
        return new AuthenticatedSession(
                existingAccessToken,
                existingTokenType,
                staffId,
                fullName,
                email,
                accountStatus,
                roleCode,
                roleName,
                branch,
                permissionCodes,
                dashboardTarget,
                expiresAtRaw,
                message
        );
    }

    public boolean hasAccessToken() {
        return accessToken != null && !accessToken.isBlank();
    }

    public boolean isActiveAccount() {
        return ACTIVE_STATUS.equalsIgnoreCase(accountStatus);
    }

    /**
     * Verifies branch assignment rules on the client: global {@code ADMIN} may have no branch
     * (or an active branch), whereas operational roles require an assigned {@code ACTIVE} branch.
     */
    public boolean isBranchAcceptable() {
        if (StaffRole.ADMIN.name().equals(roleCode)) {
            return branch == null || branch.isActive();
        }
        return branch != null && branch.isActive();
    }

    /**
     * Parses the ISO-8601 {@code expires_at} timestamp returned by FastAPI.
     */
    public Optional<Instant> expiresAt() {
        if (expiresAtRaw == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(OffsetDateTime.parse(expiresAtRaw).toInstant());
        } catch (DateTimeParseException ex) {
            try {
                return Optional.of(Instant.parse(expiresAtRaw));
            } catch (DateTimeParseException ignored) {
                return Optional.empty();
            }
        }
    }

    /**
     * Returns {@code true} when {@code now} is at or after {@link #expiresAt()}.
     */
    public boolean isExpired(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        Optional<Instant> parsedExpiry = expiresAt();
        return parsedExpiry.isPresent() && !now.isBefore(parsedExpiry.get());
    }

    public boolean hasPermission(PermissionCode permission) {
        return permission != null && permissionCodes.contains(permission.name());
    }

    public boolean hasPermission(String rawPermissionCode) {
        if (rawPermissionCode == null || rawPermissionCode.isBlank()) {
            return false;
        }
        return permissionCodes.contains(rawPermissionCode.trim().toUpperCase(Locale.ROOT));
    }

    /**
     * Returns all known {@link PermissionCode} constants granted to this session.
     */
    public Set<PermissionCode> grantedPermissions() {
        EnumSet<PermissionCode> granted = EnumSet.noneOf(PermissionCode.class);
        for (String code : permissionCodes) {
            PermissionCode.fromCode(code).ifPresent(granted::add);
        }
        return Collections.unmodifiableSet(granted);
    }

    public Optional<StaffRole> resolvedStaffRole() {
        if (roleCode.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(StaffRole.valueOf(roleCode));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    public Optional<DashboardTarget> resolvedDashboardTarget() {
        Optional<DashboardTarget> fromTarget = DashboardTarget.fromTargetCode(dashboardTarget);
        if (fromTarget.isPresent()) {
            return fromTarget;
        }
        return DashboardTarget.forRoleCode(roleCode);
    }

    /**
     * Human-readable branch label for top navigation headers and directory cards.
     */
    public String branchDisplayLabel() {
        if (branch != null && !branch.displayLabel().isEmpty()) {
            return branch.displayLabel();
        }
        if (StaffRole.ADMIN.name().equals(roleCode)) {
            return "All Branches (Head Office)";
        }
        return "Unassigned";
    }

    /**
     * Generates 1–2 uppercase avatar initials from {@link #fullName()} (e.g., {@code "KP"}).
     */
    public String initials() {
        if (fullName.isEmpty()) {
            return staffId.isEmpty() ? "?" : staffId.substring(0, Math.min(2, staffId.length()));
        }
        String[] parts = fullName.trim().split("\\s+");
        if (parts.length == 1) {
            String word = parts[0].toUpperCase(Locale.ROOT);
            return word.substring(0, Math.min(2, word.length()));
        }
        char first = Character.toUpperCase(parts[0].charAt(0));
        char last = Character.toUpperCase(parts[parts.length - 1].charAt(0));
        return "" + first + last;
    }

    private static Set<String> normalizePermissions(Set<String> rawPermissions) {
        if (rawPermissions == null || rawPermissions.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String item : rawPermissions) {
            if (item != null && !item.isBlank()) {
                normalized.add(item.trim().toUpperCase(Locale.ROOT));
            }
        }
        return Collections.unmodifiableSet(normalized);
    }

    @Override
    public String toString() {
        // Never include accessToken in toString() output.
        return "AuthenticatedSession[staffId=" + staffId
                + ", fullName=" + fullName
                + ", roleCode=" + roleCode
                + ", accountStatus=" + accountStatus
                + ", branch=" + (branch == null ? "null" : branch.branchCode())
                + ", dashboardTarget=" + dashboardTarget
                + ", permissionsCount=" + permissionCodes.size()
                + ", expiresAt=" + expiresAtRaw + "]";
    }
}
