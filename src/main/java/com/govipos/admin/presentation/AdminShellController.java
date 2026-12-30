package com.govipos.admin.presentation;

import com.govipos.admin.infrastructure.api.AdminStaffApiClient;
import com.govipos.common.api.BackendApiClient;
import java.io.IOException;
import java.net.URL;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.SVGPath;

/**
 * JavaFX Controller for the GoviPOS Admin Dashboard Shell ({@code AdminShell.fxml}).
 *
 * <p>Uses the shared GoviPOS header conventions ({@code .header-bar}, {@code .logo-box},
 * {@code .change-role-btn}, {@code .role-dropdown-menu}, {@code .officer-name},
 * {@code .officer-role}, {@code .avatar-circle}) while providing an Admin-only default-hidden
 * sidebar toggled via the hamburger button.
 */
public class AdminShellController {

    public static final String STAFF_ROLE_MANAGEMENT_FXML = "/com/govipos/admin/StaffRoleManagementView.fxml";
    public static final String STAFF_REGISTRATION_FXML = "/com/govipos/admin/StaffRegistrationView.fxml";

    private static final String HAMBURGER_OPEN_CLASS = "admin-hamburger-btn-open";
    private static final String NAV_ACTIVE_CLASS = "admin-nav-btn-active";
    private static final String SUBNAV_ACTIVE_CLASS = "admin-subnav-btn-active";

    private static final String STATUS_ONLINE_PILL = "admin-status-online";
    private static final String STATUS_OFFLINE_PILL = "admin-status-offline";
    private static final String STATUS_ONLINE_DOT = "admin-status-dot-online";
    private static final String STATUS_OFFLINE_DOT = "admin-status-dot-offline";
    private static final String STATUS_ONLINE_TEXT = "admin-status-text-online";
    private static final String STATUS_OFFLINE_TEXT = "admin-status-text-offline";

    private static final List<String> AVAILABLE_ROLES = List.of(
            "Admin",
            "Cashier",
            "Branch Manager",
            "Inventory Manager"
    );

    // --- Root & Header Controls ---
    @FXML private BorderPane adminRootShell;
    @FXML private HBox headerBar;
    @FXML private Button sidebarToggleBtn;
    @FXML private Button changeRoleBtn;
    @FXML private HBox onlineBadge;
    @FXML private Circle onlineStatusDot;
    @FXML private Label onlineStatusLabel;
    @FXML private Button profileMenuBtn;
    @FXML private Label profileNameLabel;
    @FXML private Label profileRoleLabel;

    // --- Collapsible Left Sidebar & Expandable Dropdown Groups ---
    @FXML private ScrollPane sidebarWrapper;
    @FXML private VBox sidebarMenuBox;
    @FXML private Button navDashboardBtn;

    @FXML private Button navPosTerminalsGroupBtn;
    @FXML private SVGPath posTerminalsChevron;
    @FXML private VBox posTerminalsSubMenu;
    @FXML private Button navPosDirectoryBtn;
    @FXML private Button navPosStatusBtn;

    @FXML private Button navUserAccountsGroupBtn;
    @FXML private SVGPath userAccountsChevron;
    @FXML private VBox userAccountsSubMenu;
    @FXML private Button navRegisterStaffBtn;
    @FXML private Button navAssignRoleBtn;

    @FXML private Button navPerformanceGroupBtn;
    @FXML private SVGPath performanceChevron;
    @FXML private VBox performanceSubMenu;
    @FXML private Button navPerformanceRevenueBtn;
    @FXML private Button navPerformanceProvinceBtn;

    @FXML private Button navReportsGroupBtn;
    @FXML private SVGPath reportsChevron;
    @FXML private VBox reportsSubMenu;
    @FXML private Button navEnterpriseReportsBtn;

    @FXML private Button navMonitoringGroupBtn;
    @FXML private SVGPath monitoringChevron;
    @FXML private VBox monitoringSubMenu;
    @FXML private Button navSystemHealthBtn;

    // --- Main Workspace & Prepared Dashboard Slots ---
    @FXML private ScrollPane workspaceScrollPane;
    @FXML private StackPane workspaceContentHost;
    @FXML private VBox dashboardOverviewPane;
    @FXML private Label previewNoticeLabel;
    @FXML private GridPane topSummaryCardsGrid;
    @FXML private VBox branchesCardSlot;
    @FXML private VBox assignRoleCardSlot;
    @FXML private VBox alertsCardSlot;
    @FXML private GridPane bottomAnalyticsGrid;
    @FXML private VBox performanceChartSlot;
    @FXML private VBox provinceSalesChartSlot;

    @FXML private VBox sectionPlaceholderPane;
    @FXML private Label sectionTitleLabel;
    @FXML private Label sectionDescriptionLabel;

    private final Map<AdminSection, Node> customSectionViews = new EnumMap<>(AdminSection.class);

    private boolean sidebarVisible = false;
    private boolean onlineStatus = true;
    private AdminSection activeSection = AdminSection.DASHBOARD;
    private AdminSection registrationReturnSection = AdminSection.DASHBOARD;
    private Node activeCustomView;
    private StaffRoleManagementController staffRoleManagementController;
    private StaffRegistrationController staffRegistrationController;

    private String adminFullName = "System Admin";
    private String adminRoleLabel = "Administrator";
    private String adminStaffId = "";

    private ContextMenu changeRoleMenu;
    private ContextMenu profileMenu;

    private Consumer<String> onChangeRoleRequested;
    private Runnable onLogoutRequested;

    @FXML
    private void initialize() {
        // Keep the sidebar hidden by default when the Admin Dashboard opens.
        applySidebarVisibility(false);
        setOnlineStatus(true);
        setAdminIdentity(adminFullName, adminRoleLabel, adminStaffId);
        buildChangeRoleContextMenu();
        buildProfileContextMenu();
        initializeBuiltInSectionViews();
        navigateToSection(AdminSection.DASHBOARD);
    }

    /**
     * Toggles the Admin left sidebar strictly when clicking the hamburger button.
     */
    @FXML
    public void onToggleSidebar() {
        applySidebarVisibility(!sidebarVisible);
    }

    public boolean isSidebarVisible() {
        return sidebarVisible;
    }

    public AdminSection getActiveSection() {
        return activeSection;
    }

    public boolean isOnlineStatus() {
        return onlineStatus;
    }

    /**
     * Updates the header identity labels (ready to bind to {@code AuthenticatedSession} during Login Integration).
     */
    public void setAdminIdentity(String fullName, String roleLabel, String staffId) {
        this.adminFullName = (fullName == null || fullName.isBlank()) ? "System Admin" : fullName.trim();
        this.adminRoleLabel = (roleLabel == null || roleLabel.isBlank()) ? "Administrator" : roleLabel.trim();
        this.adminStaffId = staffId == null ? "" : staffId.trim();

        if (profileNameLabel != null) {
            profileNameLabel.setText(this.adminFullName);
        }
        if (profileRoleLabel != null) {
            profileRoleLabel.setText(this.adminRoleLabel);
        }
        buildProfileContextMenu();
    }

    /**
     * Updates the compact Online / Offline status indicator pill in the top header bar.
     */
    public void setOnlineStatus(boolean online) {
        this.onlineStatus = online;
        if (onlineBadge == null || onlineStatusDot == null || onlineStatusLabel == null) {
            return;
        }
        onlineBadge.getStyleClass().removeAll(STATUS_ONLINE_PILL, STATUS_OFFLINE_PILL);
        onlineBadge.getStyleClass().add(online ? STATUS_ONLINE_PILL : STATUS_OFFLINE_PILL);

        onlineStatusDot.getStyleClass().removeAll(STATUS_ONLINE_DOT, STATUS_OFFLINE_DOT);
        onlineStatusDot.getStyleClass().add(online ? STATUS_ONLINE_DOT : STATUS_OFFLINE_DOT);

        onlineStatusLabel.getStyleClass().removeAll(STATUS_ONLINE_TEXT, STATUS_OFFLINE_TEXT);
        onlineStatusLabel.getStyleClass().add(online ? STATUS_ONLINE_TEXT : STATUS_OFFLINE_TEXT);
        onlineStatusLabel.setText(online ? "Online" : "Offline");
    }

    /**
     * Registers a dedicated JavaFX view (such as {@code StaffRegistrationView} or {@code AssignRoleView})
     * so future subtasks can mount screens inside the central workspace cleanly.
     */
    public void registerSectionView(AdminSection section, Node customView) {
        Objects.requireNonNull(section, "section must not be null");
        if (customView == null) {
            customSectionViews.remove(section);
        } else {
            customSectionViews.put(section, customView);
        }
        if (activeSection == section) {
            navigateToSection(section);
        }
    }

    public void configureBackendApiClient(BackendApiClient apiClient) {
        if (apiClient == null) {
            return;
        }
        AdminStaffApiClient adminStaffApiClient = new AdminStaffApiClient(apiClient);
        if (staffRegistrationController != null) {
            staffRegistrationController.setApiClient(adminStaffApiClient);
        }
    }

    public void setOnChangeRoleRequested(Consumer<String> onChangeRoleRequested) {
        this.onChangeRoleRequested = onChangeRoleRequested;
    }

    public void setOnLogoutRequested(Runnable onLogoutRequested) {
        this.onLogoutRequested = onLogoutRequested;
    }

    /**
     * Switches the central workspace to the requested {@link AdminSection} and updates active navigation styles.
     */
    public void navigateToSection(AdminSection section) {
        Objects.requireNonNull(section, "section must not be null");
        this.activeSection = section;

        if (activeCustomView != null && workspaceContentHost != null) {
            workspaceContentHost.getChildren().remove(activeCustomView);
            activeCustomView = null;
        }

        if (section == AdminSection.REGISTER_STAFF || section == AdminSection.ASSIGN_ROLE) {
            setSubMenuExpanded(userAccountsSubMenu, userAccountsChevron, true);
        }

        if (section == AdminSection.DASHBOARD) {
            setNodeDisplayed(dashboardOverviewPane, true);
            setNodeDisplayed(sectionPlaceholderPane, false);
        } else {
            setNodeDisplayed(dashboardOverviewPane, false);
            Node customView = customSectionViews.get(section);
            if (customView != null && workspaceContentHost != null) {
                setNodeDisplayed(sectionPlaceholderPane, false);
                activeCustomView = customView;
                workspaceContentHost.getChildren().add(customView);
            } else {
                if (sectionTitleLabel != null) {
                    sectionTitleLabel.setText(section.title());
                }
                if (sectionDescriptionLabel != null) {
                    sectionDescriptionLabel.setText(section.placeholderDescription());
                }
                setNodeDisplayed(sectionPlaceholderPane, true);
            }
        }

        updateActiveNavHighlight(section);
        if (workspaceScrollPane != null) {
            workspaceScrollPane.setVvalue(0.0);
        }
    }

    // --- Sidebar Dropdown Group Toggles ---

    @FXML
    public void onTogglePosTerminalsGroup() {
        toggleSubMenu(posTerminalsSubMenu, posTerminalsChevron);
    }

    @FXML
    public void onToggleUserAccountsGroup() {
        toggleSubMenu(userAccountsSubMenu, userAccountsChevron);
    }

    @FXML
    public void onTogglePerformanceGroup() {
        toggleSubMenu(performanceSubMenu, performanceChevron);
    }

    @FXML
    public void onToggleReportsGroup() {
        toggleSubMenu(reportsSubMenu, reportsChevron);
    }

    @FXML
    public void onToggleMonitoringGroup() {
        toggleSubMenu(monitoringSubMenu, monitoringChevron);
    }

    public boolean isUserAccountsExpanded() {
        return userAccountsSubMenu != null && userAccountsSubMenu.isVisible();
    }

    // --- Sidebar Item Selection Handlers ---

    @FXML
    public void onSelectDashboard() {
        hidePreviewNotice();
        navigateToSection(AdminSection.DASHBOARD);
    }

    @FXML
    public void onSelectPosDirectory() {
        navigateToSection(AdminSection.POS_TERMINALS);
    }

    @FXML
    public void onSelectPosStatus() {
        navigateToSection(AdminSection.TERMINAL_STATUS);
    }

    @FXML
    public void onSelectRegisterStaff() {
        openRegisterStaffFrom(AdminSection.DASHBOARD);
    }

    @FXML
    public void onSelectAssignRole() {
        navigateToSection(AdminSection.ASSIGN_ROLE);
    }

    @FXML
    public void onAssignRoleCardClicked() {
        navigateToSection(AdminSection.ASSIGN_ROLE);
    }

    public void openRegisterStaffFrom(AdminSection returnSection) {
        this.registrationReturnSection = returnSection == null ? AdminSection.DASHBOARD : returnSection;
        if (staffRegistrationController != null) {
            String backLabel = this.registrationReturnSection == AdminSection.ASSIGN_ROLE
                    ? "←  Back to Staff Role & Access Management"
                    : "←  Back to Admin Dashboard";
            staffRegistrationController.setBackButtonText(backLabel);
            staffRegistrationController.reloadOptionsAsync();
        }
        navigateToSection(AdminSection.REGISTER_STAFF);
    }

    public StaffRoleManagementController getStaffRoleManagementController() {
        return staffRoleManagementController;
    }

    public StaffRegistrationController getStaffRegistrationController() {
        return staffRegistrationController;
    }

    private void initializeBuiltInSectionViews() {
        loadStaffRoleManagementView();
        loadStaffRegistrationView();
    }

    private void loadStaffRoleManagementView() {
        URL fxmlUrl = getClass().getResource(STAFF_ROLE_MANAGEMENT_FXML);
        if (fxmlUrl == null) {
            return;
        }
        try {
            FXMLLoader loader = new FXMLLoader(fxmlUrl);
            Node view = loader.load();
            StaffRoleManagementController controller = loader.getController();
            if (controller != null) {
                controller.setOnBackToDashboard(() -> navigateToSection(AdminSection.DASHBOARD));
                controller.setOnAddNewStaff(() -> openRegisterStaffFrom(AdminSection.ASSIGN_ROLE));
                this.staffRoleManagementController = controller;
            }
            customSectionViews.put(AdminSection.ASSIGN_ROLE, view);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to load " + STAFF_ROLE_MANAGEMENT_FXML, ex);
        }
    }

    private void loadStaffRegistrationView() {
        URL fxmlUrl = getClass().getResource(STAFF_REGISTRATION_FXML);
        if (fxmlUrl == null) {
            return;
        }
        try {
            FXMLLoader loader = new FXMLLoader(fxmlUrl);
            Node view = loader.load();
            StaffRegistrationController controller = loader.getController();
            if (controller != null) {
                controller.setOnBack(() -> navigateToSection(registrationReturnSection));
                controller.setOnCancel(() -> navigateToSection(registrationReturnSection));
                this.staffRegistrationController = controller;
            }
            customSectionViews.put(AdminSection.REGISTER_STAFF, view);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to load " + STAFF_REGISTRATION_FXML, ex);
        }
    }

    @FXML
    public void onSelectPerformanceRevenue() {
        navigateToSection(AdminSection.PERFORMANCE_REVENUE);
    }

    @FXML
    public void onSelectPerformanceProvince() {
        navigateToSection(AdminSection.PERFORMANCE_PROVINCE);
    }

    @FXML
    public void onSelectReports() {
        navigateToSection(AdminSection.REPORTS);
    }

    @FXML
    public void onSelectMonitoring() {
        navigateToSection(AdminSection.SYSTEM_MONITORING);
    }

    // --- Header Dropdown Menu Handlers (Reusing shared .role-dropdown-menu styling) ---

    @FXML
    private void onOpenChangeRoleMenu() {
        if (changeRoleBtn == null) {
            return;
        }
        if (changeRoleMenu == null) {
            buildChangeRoleContextMenu();
        }
        if (changeRoleMenu.isShowing()) {
            changeRoleMenu.hide();
        } else {
            changeRoleMenu.show(changeRoleBtn, Side.BOTTOM, 0, 4);
        }
    }

    @FXML
    private void onOpenProfileMenu() {
        if (profileMenuBtn == null) {
            return;
        }
        if (profileMenu == null) {
            buildProfileContextMenu();
        }
        if (profileMenu.isShowing()) {
            profileMenu.hide();
        } else {
            profileMenu.show(profileMenuBtn, Side.BOTTOM, 0, 4);
        }
    }

    private void applySidebarVisibility(boolean visible) {
        this.sidebarVisible = visible;
        setNodeDisplayed(sidebarWrapper, visible);

        if (sidebarToggleBtn != null) {
            sidebarToggleBtn.getStyleClass().remove(HAMBURGER_OPEN_CLASS);
            if (visible) {
                sidebarToggleBtn.getStyleClass().add(HAMBURGER_OPEN_CLASS);
            }
            sidebarToggleBtn.setTooltip(new Tooltip(
                    visible ? "Hide navigation menu" : "Show navigation menu"
            ));
        }
    }

    private void toggleSubMenu(VBox subMenu, SVGPath chevron) {
        if (subMenu == null) {
            return;
        }
        setSubMenuExpanded(subMenu, chevron, !subMenu.isVisible());
    }

    private static void setSubMenuExpanded(VBox subMenu, SVGPath chevron, boolean expanded) {
        setNodeDisplayed(subMenu, expanded);
        if (chevron != null) {
            chevron.setRotate(expanded ? 180.0 : 0.0);
        }
    }

    private void updateActiveNavHighlight(AdminSection section) {
        setStyleClassPresent(navDashboardBtn, NAV_ACTIVE_CLASS, section == AdminSection.DASHBOARD);

        setStyleClassPresent(navPosDirectoryBtn, SUBNAV_ACTIVE_CLASS, section == AdminSection.POS_TERMINALS);
        setStyleClassPresent(navPosStatusBtn, SUBNAV_ACTIVE_CLASS, section == AdminSection.TERMINAL_STATUS);
        setStyleClassPresent(navRegisterStaffBtn, SUBNAV_ACTIVE_CLASS, section == AdminSection.REGISTER_STAFF);
        setStyleClassPresent(navAssignRoleBtn, SUBNAV_ACTIVE_CLASS, section == AdminSection.ASSIGN_ROLE);
        setStyleClassPresent(navPerformanceRevenueBtn, SUBNAV_ACTIVE_CLASS, section == AdminSection.PERFORMANCE_REVENUE);
        setStyleClassPresent(navPerformanceProvinceBtn, SUBNAV_ACTIVE_CLASS, section == AdminSection.PERFORMANCE_PROVINCE);
        setStyleClassPresent(navEnterpriseReportsBtn, SUBNAV_ACTIVE_CLASS, section == AdminSection.REPORTS);
        setStyleClassPresent(navSystemHealthBtn, SUBNAV_ACTIVE_CLASS, section == AdminSection.SYSTEM_MONITORING);
    }

    private void buildChangeRoleContextMenu() {
        changeRoleMenu = new ContextMenu();
        changeRoleMenu.getStyleClass().add("role-dropdown-menu");

        for (String roleName : AVAILABLE_ROLES) {
            MenuItem item = new MenuItem(roleName);
            item.getStyleClass().add("role-menu-item");
            item.setOnAction(e -> {
                if (onChangeRoleRequested != null) {
                    onChangeRoleRequested.accept(roleName);
                } else {
                    navigateToSection(AdminSection.DASHBOARD);
                    showPreviewNotice("Change role (" + roleName + ") ready for Login Integration.");
                }
            });
            changeRoleMenu.getItems().add(item);
        }
    }

    private void buildProfileContextMenu() {
        profileMenu = new ContextMenu();
        profileMenu.getStyleClass().add("role-dropdown-menu");

        String identitySummary = adminStaffId.isEmpty()
                ? adminFullName + " (" + adminRoleLabel + ")"
                : adminFullName + " • " + adminStaffId;
        MenuItem headerItem = new MenuItem(identitySummary);
        headerItem.setDisable(true);

        MenuItem registerItem = new MenuItem("Register Staff");
        registerItem.setOnAction(e -> onSelectRegisterStaff());

        MenuItem assignRoleItem = new MenuItem("Assign Role");
        assignRoleItem.setOnAction(e -> onSelectAssignRole());

        MenuItem signOutItem = new MenuItem("Sign Out");
        signOutItem.setOnAction(e -> {
            if (onLogoutRequested != null) {
                onLogoutRequested.run();
            } else {
                navigateToSection(AdminSection.DASHBOARD);
                showPreviewNotice("Sign Out ready for Login Integration.");
            }
        });

        profileMenu.getItems().setAll(
                headerItem,
                new SeparatorMenuItem(),
                registerItem,
                assignRoleItem,
                new SeparatorMenuItem(),
                signOutItem
        );
    }

    private void showPreviewNotice(String message) {
        if (previewNoticeLabel != null) {
            previewNoticeLabel.setText(message);
            setNodeDisplayed(previewNoticeLabel, true);
        }
    }

    private void hidePreviewNotice() {
        if (previewNoticeLabel != null) {
            previewNoticeLabel.setText("");
            setNodeDisplayed(previewNoticeLabel, false);
        }
    }

    private static void setNodeDisplayed(Node node, boolean displayed) {
        if (node != null) {
            node.setVisible(displayed);
            node.setManaged(displayed);
        }
    }

    private static void setStyleClassPresent(Node node, String styleClass, boolean present) {
        if (node == null) {
            return;
        }
        if (present) {
            if (!node.getStyleClass().contains(styleClass)) {
                node.getStyleClass().add(styleClass);
            }
        } else {
            node.getStyleClass().remove(styleClass);
        }
    }
}
