package com.govipos.admin.presentation;

import java.util.List;
import java.util.Locale;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;

/**
 * Frontend UI Controller for the GoviPOS Staff Role &amp; Access Management screen
 * ({@code StaffRoleManagementView.fxml}).
 *
 * <p>Subtask 4.3 scope: renders the staff directory, search bar, and Quick Assign panel with
 * sample UI preview data and wires navigation callbacks only (no backend or database calls).
 */
public class StaffRoleManagementController {

    private static final String EDIT_ICON_SVG =
            "M11 4H4a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7 "
                    + "M18.5 2.5a2.121 2.121 0 0 1 3 3L12 15l-4 1 1-4 9.5-9.5z";

    private static final String REVOKE_ICON_SVG =
            "M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20z M4.93 4.93l14.14 14.14";

    private static final String MANAGER_BADGE_SVG =
            "M12 2l3 3h4v4l3 3-3 3v4h-4l-3 3-3-3H5v-4l-3-3 3-3V5h4l3-3z";

    private static final List<StaffDirectoryEntry> SAMPLE_STAFF = List.of(
            new StaffDirectoryEntry(
                    "PK",
                    "Priyantha Kumara",
                    "EMP-2024-081",
                    "Downtown AgroHub",
                    "#102",
                    "Cashier",
                    "Active today",
                    "14:20",
                    "rbac-avatar-mint",
                    "rbac-role-pill-cashier",
                    false
            ),
            new StaffDirectoryEntry(
                    "RJ",
                    "Roshan Jayawardena",
                    "EMP-2023-114",
                    "Downtown AgroHub",
                    "#102",
                    "Inventory Officer",
                    "Active today",
                    "14:02",
                    "rbac-avatar-gray",
                    "rbac-role-pill-inventory",
                    false
            ),
            new StaffDirectoryEntry(
                    "KP",
                    "Kavinda Perera",
                    "EMP-2022-045",
                    "Downtown AgroHub",
                    "#102",
                    "Branch Manager",
                    "Active today",
                    "14:32",
                    "rbac-avatar-dark",
                    "rbac-role-pill-manager",
                    true
            )
    );

    private static final List<String> ROLE_OPTIONS = List.of(
            "Cashier",
            "Inventory Officer",
            "Branch Manager",
            "Admin"
    );

    private static final List<String> BRANCH_OPTIONS = List.of(
            "Downtown AgroHub #102",
            "Piliyandala #01",
            "Kandy Central #04",
            "Galle Hub #08"
    );

    @FXML private Button backToDashboardBtn;
    @FXML private Button addNewStaffBtn;
    @FXML private TextField staffSearchField;
    @FXML private Label directoryCountLabel;
    @FXML private VBox staffRowsContainer;
    @FXML private VBox emptyDirectoryBox;
    @FXML private ComboBox<String> quickAssignStaffCombo;
    @FXML private ComboBox<String> quickAssignRoleCombo;
    @FXML private ComboBox<String> quickAssignBranchCombo;
    @FXML private Button saveRoleAssignmentBtn;
    @FXML private Label quickAssignFeedbackLabel;

    private Runnable onBackToDashboard;
    private Runnable onAddNewStaff;

    @FXML
    private void initialize() {
        populateQuickAssignControls();
        renderStaffDirectory("");
        if (staffSearchField != null) {
            staffSearchField.textProperty().addListener((obs, oldVal, newVal) ->
                    renderStaffDirectory(newVal == null ? "" : newVal)
            );
        }
    }

    public void setOnBackToDashboard(Runnable onBackToDashboard) {
        this.onBackToDashboard = onBackToDashboard;
    }

    public void setOnAddNewStaff(Runnable onAddNewStaff) {
        this.onAddNewStaff = onAddNewStaff;
    }

    public int getDisplayedStaffCount() {
        return staffRowsContainer == null ? 0 : staffRowsContainer.getChildren().size();
    }

    @FXML
    private void onBackToDashboard() {
        hideFeedback();
        if (onBackToDashboard != null) {
            onBackToDashboard.run();
        }
    }

    @FXML
    private void onAddNewStaff() {
        hideFeedback();
        if (onAddNewStaff != null) {
            onAddNewStaff.run();
        }
    }

    @FXML
    private void onSaveRoleAssignment() {
        String selectedStaff = quickAssignStaffCombo != null ? quickAssignStaffCombo.getValue() : null;
        String selectedRole = quickAssignRoleCombo != null ? quickAssignRoleCombo.getValue() : null;
        String selectedBranch = quickAssignBranchCombo != null ? quickAssignBranchCombo.getValue() : null;

        if (selectedStaff == null || selectedStaff.isBlank()) {
            showFeedback("Select a staff member to preview Quick Assign.");
            return;
        }
        String roleSummary = (selectedRole == null || selectedRole.isBlank()) ? "Unchanged" : selectedRole;
        String branchSummary = (selectedBranch == null || selectedBranch.isBlank()) ? "Unchanged" : selectedBranch;
        showFeedback("UI Preview: " + selectedStaff + " → " + roleSummary + " (" + branchSummary + ").");
    }

    private void populateQuickAssignControls() {
        if (quickAssignStaffCombo != null) {
            List<String> staffLabels = SAMPLE_STAFF.stream()
                    .map(entry -> entry.fullName() + " (" + entry.employeeId() + ")")
                    .toList();
            quickAssignStaffCombo.setItems(FXCollections.observableArrayList(staffLabels));
        }
        if (quickAssignRoleCombo != null) {
            quickAssignRoleCombo.setItems(FXCollections.observableArrayList(ROLE_OPTIONS));
            quickAssignRoleCombo.setValue("Cashier");
        }
        if (quickAssignBranchCombo != null) {
            quickAssignBranchCombo.setItems(FXCollections.observableArrayList(BRANCH_OPTIONS));
        }
    }

    private void renderStaffDirectory(String rawQuery) {
        if (staffRowsContainer == null) {
            return;
        }
        String query = rawQuery.trim().toLowerCase(Locale.ROOT);
        List<StaffDirectoryEntry> filtered = SAMPLE_STAFF.stream()
                .filter(entry -> matchesQuery(entry, query))
                .toList();

        staffRowsContainer.getChildren().clear();
        for (int i = 0; i < filtered.size(); i++) {
            staffRowsContainer.getChildren().add(buildStaffRow(filtered.get(i), i == filtered.size() - 1));
        }

        boolean isEmpty = filtered.isEmpty();
        if (emptyDirectoryBox != null) {
            emptyDirectoryBox.setVisible(isEmpty);
            emptyDirectoryBox.setManaged(isEmpty);
        }
        if (directoryCountLabel != null) {
            directoryCountLabel.setText(filtered.size() + (filtered.size() == 1 ? " staff member" : " staff members"));
        }
    }

    private static boolean matchesQuery(StaffDirectoryEntry entry, String query) {
        if (query.isEmpty()) {
            return true;
        }
        return entry.fullName().toLowerCase(Locale.ROOT).contains(query)
                || entry.employeeId().toLowerCase(Locale.ROOT).contains(query)
                || entry.branchName().toLowerCase(Locale.ROOT).contains(query)
                || entry.branchCode().toLowerCase(Locale.ROOT).contains(query)
                || entry.roleName().toLowerCase(Locale.ROOT).contains(query);
    }

    private GridPane buildStaffRow(StaffDirectoryEntry entry, boolean isLastRow) {
        GridPane row = new GridPane();
        row.setHgap(12.0);
        row.getStyleClass().add("rbac-table-row");
        if (isLastRow) {
            row.getStyleClass().add("rbac-table-row-last");
        }

        row.getColumnConstraints().addAll(
                percentColumn(31.0, Priority.ALWAYS),
                percentColumn(21.0, Priority.ALWAYS),
                percentColumn(21.0, Priority.ALWAYS),
                percentColumn(15.0, Priority.ALWAYS),
                percentColumn(12.0, Priority.NEVER)
        );

        // Column 0: Avatar + Name + Employee ID
        StackPane avatar = new StackPane();
        avatar.setMinSize(36.0, 36.0);
        avatar.setPrefSize(36.0, 36.0);
        avatar.setMaxSize(36.0, 36.0);
        avatar.getStyleClass().addAll("rbac-avatar", entry.avatarStyleClass());
        Label initialsLabel = new Label(entry.initials());
        initialsLabel.getStyleClass().add(
                "rbac-avatar-dark".equals(entry.avatarStyleClass())
                        ? "rbac-avatar-text-light"
                        : "rbac-avatar-text-dark"
        );
        avatar.getChildren().add(initialsLabel);

        HBox nameRow = new HBox(6.0);
        nameRow.setAlignment(Pos.CENTER_LEFT);
        Label nameLabel = new Label(entry.fullName());
        nameLabel.getStyleClass().add("rbac-staff-name");
        nameRow.getChildren().add(nameLabel);
        if (entry.showLeadBadge()) {
            SVGPath badgeIcon = new SVGPath();
            badgeIcon.setContent(MANAGER_BADGE_SVG);
            badgeIcon.getStyleClass().add("rbac-lead-badge-icon");
            nameRow.getChildren().add(badgeIcon);
        }

        Label idLabel = new Label(entry.employeeId());
        idLabel.getStyleClass().add("rbac-staff-id");

        VBox identityBox = new VBox(2.0, nameRow, idLabel);
        identityBox.setAlignment(Pos.CENTER_LEFT);

        HBox staffCell = new HBox(12.0, avatar, identityBox);
        staffCell.setAlignment(Pos.CENTER_LEFT);
        row.add(staffCell, 0, 0);

        // Column 1: Assigned Branch
        Label branchNameLabel = new Label(entry.branchName());
        branchNameLabel.getStyleClass().add("rbac-branch-text");
        Label branchCodeLabel = new Label(entry.branchCode());
        branchCodeLabel.getStyleClass().add("rbac-branch-code");
        VBox branchCell = new VBox(1.0, branchNameLabel, branchCodeLabel);
        branchCell.setAlignment(Pos.CENTER_LEFT);
        row.add(branchCell, 1, 0);

        // Column 2: Role Assignment Pill
        Label rolePill = new Label(entry.roleName());
        rolePill.getStyleClass().addAll("rbac-role-pill", entry.rolePillStyleClass());
        HBox roleCell = new HBox(rolePill);
        roleCell.setAlignment(Pos.CENTER_LEFT);
        row.add(roleCell, 2, 0);

        // Column 3: Last Activity
        Label activityDayLabel = new Label(entry.activityDay());
        activityDayLabel.getStyleClass().add("rbac-activity-text");
        Label activityTimeLabel = new Label(entry.activityTime());
        activityTimeLabel.getStyleClass().add("rbac-activity-time");
        VBox activityCell = new VBox(1.0, activityDayLabel, activityTimeLabel);
        activityCell.setAlignment(Pos.CENTER_LEFT);
        row.add(activityCell, 3, 0);

        // Column 4: Actions (Edit / Quick Select + Revoke Preview)
        Button editBtn = createActionIconButton(EDIT_ICON_SVG, "Load into Quick Assign", "rbac-row-action-btn");
        editBtn.setOnAction(e -> selectIntoQuickAssign(entry));

        Button revokeBtn = createActionIconButton(REVOKE_ICON_SVG, "Deactivate / Revoke Access (UI Preview)", "rbac-row-action-btn");
        revokeBtn.setOnAction(e -> showFeedback("UI Preview: Access action selected for " + entry.fullName() + "."));

        HBox actionsCell = new HBox(6.0, editBtn, revokeBtn);
        actionsCell.setAlignment(Pos.CENTER);
        GridPane.setHalignment(actionsCell, HPos.CENTER);
        row.add(actionsCell, 4, 0);

        return row;
    }

    private void selectIntoQuickAssign(StaffDirectoryEntry entry) {
        if (quickAssignStaffCombo != null) {
            quickAssignStaffCombo.setValue(entry.fullName() + " (" + entry.employeeId() + ")");
        }
        if (quickAssignRoleCombo != null) {
            quickAssignRoleCombo.setValue(entry.roleName());
        }
        if (quickAssignBranchCombo != null) {
            quickAssignBranchCombo.setValue(entry.branchName() + " " + entry.branchCode());
        }
        hideFeedback();
    }

    private static Button createActionIconButton(String svgContent, String tooltipText, String styleClass) {
        SVGPath icon = new SVGPath();
        icon.setContent(svgContent);
        icon.getStyleClass().add("rbac-row-action-icon");

        Button btn = new Button();
        btn.setMnemonicParsing(false);
        btn.setGraphic(icon);
        btn.getStyleClass().add(styleClass);
        btn.setTooltip(new Tooltip(tooltipText));
        return btn;
    }

    private static ColumnConstraints percentColumn(double percent, Priority hgrow) {
        ColumnConstraints col = new ColumnConstraints();
        col.setPercentWidth(percent);
        col.setHgrow(hgrow);
        return col;
    }

    private void showFeedback(String message) {
        if (quickAssignFeedbackLabel != null) {
            quickAssignFeedbackLabel.setText(message);
            quickAssignFeedbackLabel.setVisible(true);
            quickAssignFeedbackLabel.setManaged(true);
        }
    }

    private void hideFeedback() {
        if (quickAssignFeedbackLabel != null && quickAssignFeedbackLabel.isVisible()) {
            quickAssignFeedbackLabel.setVisible(false);
            quickAssignFeedbackLabel.setManaged(false);
            quickAssignFeedbackLabel.setText("");
        }
    }

    private record StaffDirectoryEntry(
            String initials,
            String fullName,
            String employeeId,
            String branchName,
            String branchCode,
            String roleName,
            String activityDay,
            String activityTime,
            String avatarStyleClass,
            String rolePillStyleClass,
            boolean showLeadBadge
    ) {}
}
