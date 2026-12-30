package com.govipos.admin.domain.model;

/**
 * Result returned after creating a staff account, carrying the generated {@code EMP-XXXXX} Staff ID.
 */
public record RegistrationOutcome(
        StaffSummary staff,
        String message
) {}
