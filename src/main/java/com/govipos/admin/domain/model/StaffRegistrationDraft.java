package com.govipos.admin.domain.model;

import com.govipos.login.domain.model.RoleOption;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Immutable Staff Registration form payload with client-side validation rules mirrored
 * directly from backend {@code app.db.staff_integrity} so user feedback stays consistent.
 *
 * <p>Does not include a manual Staff ID because PostgreSQL ({@code staff_id_seq}) automatically
 * generates unique {@code EMP-XXXXX} IDs upon registration.
 */
public record StaffRegistrationDraft(
        RoleOption role,
        String fullName,
        String email,
        BranchOption branch,
        String password,
        String confirmPassword
) {

    public static final int MIN_FULL_NAME_LENGTH = 2;
    public static final int MAX_FULL_NAME_LENGTH = 150;
    public static final int MAX_EMAIL_LENGTH = 255;
    public static final int MIN_PASSWORD_LENGTH = 8;
    public static final int MAX_PASSWORD_LENGTH = 128;
    public static final String TEMP_NAME_PREFIX = "Temp ";

    public static final Set<String> BRANCH_REQUIRED_ROLE_CODES = Set.of(
            "BRANCH_MANAGER",
            "CASHIER",
            "INVENTORY_MANAGER"
    );

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}$");
    private static final Pattern UPPERCASE_PATTERN = Pattern.compile("[A-Z]");
    private static final Pattern LOWERCASE_PATTERN = Pattern.compile("[a-z]");
    private static final Pattern DIGIT_PATTERN = Pattern.compile("\\d");
    private static final Pattern SPECIAL_CHAR_PATTERN = Pattern.compile("[^A-Za-z0-9\\s]");

    /**
     * Checks whether a role code requires an active store branch assignment.
     */
    public static boolean isBranchRequiredForRole(String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            return false;
        }
        return BRANCH_REQUIRED_ROLE_CODES.contains(roleCode.trim().toUpperCase(Locale.ROOT));
    }

    public String normalizedFullName() {
        if (fullName == null) {
            return "";
        }
        return fullName.trim().replaceAll("\\s+", " ");
    }

    public String normalizedEmail() {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    public Optional<String> validateRole() {
        if (role == null || role.code() == null || role.code().isBlank()) {
            return Optional.of("Please select a staff role type.");
        }
        return Optional.empty();
    }

    public Optional<String> validateFullName() {
        String cleaned = normalizedFullName();
        if (cleaned.isEmpty()) {
            return Optional.of("Full name is required.");
        }
        if (cleaned.length() < MIN_FULL_NAME_LENGTH || cleaned.length() > MAX_FULL_NAME_LENGTH) {
            return Optional.of(
                    "Full name must be between " + MIN_FULL_NAME_LENGTH + " and " + MAX_FULL_NAME_LENGTH + " characters."
            );
        }
        if (cleaned.startsWith(TEMP_NAME_PREFIX)) {
            return Optional.of("Real staff full name cannot start with 'Temp '.");
        }
        return Optional.empty();
    }

    public Optional<String> validateEmail() {
        String normalized = normalizedEmail();
        if (normalized.isEmpty()) {
            return Optional.of("Work email is required.");
        }
        if (normalized.length() > MAX_EMAIL_LENGTH) {
            return Optional.of("Work email must be " + MAX_EMAIL_LENGTH + " characters or fewer.");
        }
        if (normalized.contains("..") || !EMAIL_PATTERN.matcher(normalized).matches()) {
            return Optional.of("Please enter a valid work email address.");
        }
        String[] parts = normalized.split("@", 2);
        String localPart = parts[0];
        String domainPart = parts[1];
        if (localPart.startsWith(".")
                || localPart.endsWith(".")
                || domainPart.startsWith("-")
                || domainPart.startsWith(".")) {
            return Optional.of("Please enter a valid work email address.");
        }
        return Optional.empty();
    }

    public Optional<String> validateBranch() {
        if (role != null && isBranchRequiredForRole(role.code())) {
            if (branch == null) {
                return Optional.of("An active store branch must be assigned for the " + role.name() + " role.");
            }
            if (!branch.isActive()) {
                return Optional.of("Selected branch is deactivated and cannot be assigned.");
            }
        } else if (branch != null && !branch.isActive()) {
            return Optional.of("Selected branch is deactivated and cannot be assigned.");
        }
        return Optional.empty();
    }

    public Optional<String> validatePassword() {
        if (password == null || password.isEmpty()) {
            return Optional.of("Password is required.");
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            return Optional.of("Password must be at least " + MIN_PASSWORD_LENGTH + " characters long.");
        }
        if (password.length() > MAX_PASSWORD_LENGTH) {
            return Optional.of("Password must be " + MAX_PASSWORD_LENGTH + " characters or fewer.");
        }
        if (password.chars().anyMatch(Character::isWhitespace)) {
            return Optional.of("Password cannot contain spaces.");
        }
        if (!UPPERCASE_PATTERN.matcher(password).find()) {
            return Optional.of("Password must include at least one uppercase letter.");
        }
        if (!LOWERCASE_PATTERN.matcher(password).find()) {
            return Optional.of("Password must include at least one lowercase letter.");
        }
        if (!DIGIT_PATTERN.matcher(password).find()) {
            return Optional.of("Password must include at least one number.");
        }
        if (!SPECIAL_CHAR_PATTERN.matcher(password).find()) {
            return Optional.of("Password must include at least one special character (e.g., #, @, !).");
        }
        return Optional.empty();
    }

    public Optional<String> validateConfirmPassword() {
        if (confirmPassword == null || confirmPassword.isEmpty()) {
            return Optional.of("Please confirm the password.");
        }
        if (!confirmPassword.equals(password)) {
            return Optional.of("Password and confirm password do not match.");
        }
        return Optional.empty();
    }

    /**
     * Validates all registration inputs in top-to-bottom form order.
     */
    public Optional<String> validateAll() {
        Optional<String> roleErr = validateRole();
        if (roleErr.isPresent()) return roleErr;
        Optional<String> nameErr = validateFullName();
        if (nameErr.isPresent()) return nameErr;
        Optional<String> emailErr = validateEmail();
        if (emailErr.isPresent()) return emailErr;
        Optional<String> branchErr = validateBranch();
        if (branchErr.isPresent()) return branchErr;
        Optional<String> pwErr = validatePassword();
        if (pwErr.isPresent()) return pwErr;
        return validateConfirmPassword();
    }
}
