package com.govipos.admin.presentation;

/**
 * Navigable sections hosted inside the GoviPOS Admin Dashboard shell.
 *
 * <p>Allows future feature views (such as Staff Registration and Assign Role) to plug directly
 * into {@link AdminShellController} without duplicating the header or collapsible sidebar.
 */
public enum AdminSection {
    DASHBOARD("Admin Dashboard", "Central overview workspace prepared for summary cards and analytics."),
    POS_TERMINALS("POS Terminals — Directory", "POS terminal directory workspace (scheduled for future phase)."),
    TERMINAL_STATUS("POS Terminals — Live Status", "Branch terminal connectivity workspace (scheduled for future phase)."),
    REGISTER_STAFF("Register Staff", "Staff account registration workspace (ready for Staff Registration UI)."),
    ASSIGN_ROLE("Assign Role", "Staff role and branch access management workspace (ready for Assign Role UI)."),
    PERFORMANCE_REVENUE("Performance Analysis — Business Trends", "Revenue and gross profit analytics workspace (scheduled for future phase)."),
    PERFORMANCE_PROVINCE("Performance Analysis — Province Sales", "Province-wise sales breakdown workspace (scheduled for future phase)."),
    REPORTS("Enterprise Reports", "Multi-branch operational and audit reports workspace (scheduled for future phase)."),
    SYSTEM_MONITORING("System Monitoring", "Backend service and session health workspace (scheduled for future phase).");

    private final String title;
    private final String placeholderDescription;

    AdminSection(String title, String placeholderDescription) {
        this.title = title;
        this.placeholderDescription = placeholderDescription;
    }

    public String title() {
        return title;
    }

    public String placeholderDescription() {
        return placeholderDescription;
    }
}
