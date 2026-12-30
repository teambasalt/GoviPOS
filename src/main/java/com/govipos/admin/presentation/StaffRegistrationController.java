package com.govipos.admin.presentation;

import java.util.List;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.shape.SVGPath;

/**
 * Frontend UI Controller for the GoviPOS Staff Account Registration screen
 * ({@code StaffRegistrationView.fxml}).
 *
 * <p>Subtask 4.3 scope: renders the 50/50 Staff Registration form with password visibility toggle
 * and wires Back / Cancel navigation callbacks only (no backend, database, or auth logic).
 */
public class StaffRegistrationController {

    private static final String EYE_OPEN_SVG =
            "M1 12s4-7 11-7 11 7 11 7-4 7-11 7-11-7-11-7z M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6z";

    private static final String EYE_OFF_SVG =
            "M17.94 17.94A10.94 10.94 0 0 1 12 19c-7 0-11-7-11-7a21.77 21.77 0 0 1 5.06-5.94 "
                    + "M9.9 4.24A9.12 9.12 0 0 1 12 4c7 0 11 7 11 7a21.8 21.8 0 0 1-2.16 3.19 "
                    + "M14.12 14.12a3 3 0 1 1-4.24-4.24 M1 1l22 22";

    private static final String FOCUSED_WRAPPER_CLASS = "reg-password-wrapper-focused";

    private static final List<String> ROLE_OPTIONS = List.of(
            "Cashier",
            "Inventory Officer",
            "Branch Manager",
            "Admin"
    );

    private static final List<String> BRANCH_OPTIONS = List.of(
            "Piliyandala #01",
            "Downtown AgroHub #102",
            "Kandy Central #04",
            "Galle Hub #08"
    );

    @FXML private Button backBtn;
    @FXML private ComboBox<String> roleTypeComboBox;
    @FXML private TextField fullNameField;
    @FXML private TextField workEmailField;
    @FXML private ComboBox<String> assignedBranchComboBox;
    @FXML private HBox passwordContainer;
    @FXML private PasswordField passwordField;
    @FXML private TextField visiblePasswordField;
    @FXML private Button togglePasswordBtn;
    @FXML private SVGPath eyeIconPath;
    @FXML private Button createAccountBtn;
    @FXML private Button cancelBtn;
    @FXML private Label feedbackLabel;

    private boolean passwordVisible = false;
    private Runnable onBack;
    private Runnable onCancel;

    @FXML
    private void initialize() {
        if (roleTypeComboBox != null) {
            roleTypeComboBox.setItems(FXCollections.observableArrayList(ROLE_OPTIONS));
        }
        if (assignedBranchComboBox != null) {
            assignedBranchComboBox.setItems(FXCollections.observableArrayList(BRANCH_OPTIONS));
        }
        configurePasswordVisibilitySync();
        updatePasswordToggleTooltip();
    }

    public void setOnBack(Runnable onBack) {
        this.onBack = onBack;
    }

    public void setOnCancel(Runnable onCancel) {
        this.onCancel = onCancel;
    }

    public void setBackButtonText(String text) {
        if (backBtn != null && text != null && !text.isBlank()) {
            backBtn.setText(text);
        }
    }

    public void resetForm() {
        if (roleTypeComboBox != null) {
            roleTypeComboBox.getSelectionModel().clearSelection();
            roleTypeComboBox.setValue(null);
        }
        if (fullNameField != null) {
            fullNameField.clear();
        }
        if (workEmailField != null) {
            workEmailField.clear();
        }
        if (assignedBranchComboBox != null) {
            assignedBranchComboBox.getSelectionModel().clearSelection();
            assignedBranchComboBox.setValue(null);
        }
        if (passwordField != null) {
            passwordField.clear();
        }
        if (visiblePasswordField != null) {
            visiblePasswordField.clear();
        }
        hideFeedback();
    }

    @FXML
    private void onBack() {
        hideFeedback();
        if (onBack != null) {
            onBack.run();
        }
    }

    @FXML
    private void onCancel() {
        resetForm();
        if (onCancel != null) {
            onCancel.run();
        }
    }

    @FXML
    private void onCreateAccount() {
        String name = fullNameField != null ? fullNameField.getText().trim() : "";
        String role = roleTypeComboBox != null ? roleTypeComboBox.getValue() : null;
        String summaryName = name.isEmpty() ? "New staff account" : name;
        String summaryRole = (role == null || role.isBlank()) ? "Unselected role" : role;
        showFeedback("UI Preview: Registration form ready for " + summaryName + " (" + summaryRole + ").");
    }

    @FXML
    private void onTogglePasswordVisibility() {
        int caretPosition = passwordVisible
                ? visiblePasswordField.getCaretPosition()
                : passwordField.getCaretPosition();

        passwordVisible = !passwordVisible;

        visiblePasswordField.setVisible(passwordVisible);
        visiblePasswordField.setManaged(passwordVisible);
        passwordField.setVisible(!passwordVisible);
        passwordField.setManaged(!passwordVisible);

        if (eyeIconPath != null) {
            eyeIconPath.setContent(passwordVisible ? EYE_OFF_SVG : EYE_OPEN_SVG);
        }
        updatePasswordToggleTooltip();

        TextField activeField = passwordVisible ? visiblePasswordField : passwordField;
        activeField.requestFocus();
        activeField.positionCaret(Math.min(caretPosition, activeField.getText().length()));
    }

    private void configurePasswordVisibilitySync() {
        if (visiblePasswordField != null && passwordField != null) {
            visiblePasswordField.textProperty().bindBidirectional(passwordField.textProperty());
            passwordField.focusedProperty().addListener((obs, oldVal, focused) -> updatePasswordWrapperFocus());
            visiblePasswordField.focusedProperty().addListener((obs, oldVal, focused) -> updatePasswordWrapperFocus());
        }
    }

    private void updatePasswordWrapperFocus() {
        if (passwordContainer == null) {
            return;
        }
        boolean focused = (passwordField != null && passwordField.isFocused())
                || (visiblePasswordField != null && visiblePasswordField.isFocused());
        if (focused) {
            if (!passwordContainer.getStyleClass().contains(FOCUSED_WRAPPER_CLASS)) {
                passwordContainer.getStyleClass().add(FOCUSED_WRAPPER_CLASS);
            }
        } else {
            passwordContainer.getStyleClass().remove(FOCUSED_WRAPPER_CLASS);
        }
    }

    private void updatePasswordToggleTooltip() {
        if (togglePasswordBtn != null) {
            togglePasswordBtn.setTooltip(new Tooltip(
                    passwordVisible ? "Hide password" : "Show password"
            ));
        }
    }

    private void showFeedback(String message) {
        if (feedbackLabel != null) {
            feedbackLabel.setText(message);
            feedbackLabel.setVisible(true);
            feedbackLabel.setManaged(true);
        }
    }

    private void hideFeedback() {
        if (feedbackLabel != null && feedbackLabel.isVisible()) {
            feedbackLabel.setVisible(false);
            feedbackLabel.setManaged(false);
            feedbackLabel.setText("");
        }
    }
}
