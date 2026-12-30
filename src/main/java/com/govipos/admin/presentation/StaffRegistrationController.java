package com.govipos.admin.presentation;

import com.govipos.admin.domain.model.BranchOption;
import com.govipos.admin.domain.model.RegistrationOutcome;
import com.govipos.admin.domain.model.StaffRegistrationDraft;
import com.govipos.admin.infrastructure.api.AdminStaffApiClient;
import com.govipos.common.api.ApiException;
import com.govipos.login.domain.model.RoleOption;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.shape.SVGPath;

/**
 * JavaFX Controller for the GoviPOS Staff Account Registration screen
 * ({@code StaffRegistrationView.fxml}).
 *
 * <p>Reuses {@link StaffRegistrationDraft} validation rules (matching backend
 * {@code app.db.staff_integrity}) and submits real registrations asynchronously via
 * {@link AdminStaffApiClient} to {@code POST /admin/staff}, displaying the auto-generated
 * {@code EMP-XXXXX} Staff ID upon success.
 */
public class StaffRegistrationController {

    private static final String EYE_OPEN_SVG =
            "M1 12s4-7 11-7 11 7 11 7-4 7-11 7-11-7-11-7z M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6z";

    private static final String EYE_OFF_SVG =
            "M17.94 17.94A10.94 10.94 0 0 1 12 19c-7 0-11-7-11-7a21.77 21.77 0 0 1 5.06-5.94 "
                    + "M9.9 4.24A9.12 9.12 0 0 1 12 4c7 0 11 7 11 7a21.8 21.8 0 0 1-2.16 3.19 "
                    + "M14.12 14.12a3 3 0 1 1-4.24-4.24 M1 1l22 22";

    private static final String FOCUSED_WRAPPER_CLASS = "reg-password-wrapper-focused";
    private static final String FEEDBACK_ERROR_CLASS = "reg-feedback-error";
    private static final String FEEDBACK_SUCCESS_CLASS = "reg-feedback-success";

    @FXML private Button backBtn;
    @FXML private ComboBox<RoleOption> roleTypeComboBox;
    @FXML private TextField fullNameField;
    @FXML private TextField workEmailField;
    @FXML private Label branchLabel;
    @FXML private ComboBox<BranchOption> assignedBranchComboBox;
    @FXML private HBox passwordContainer;
    @FXML private PasswordField passwordField;
    @FXML private TextField visiblePasswordField;
    @FXML private Button togglePasswordBtn;
    @FXML private SVGPath eyeIconPath;
    @FXML private Button createAccountBtn;
    @FXML private Button cancelBtn;
    @FXML private Label feedbackLabel;
    @FXML private HBox generatedIdBanner;
    @FXML private Label generatedIdTitleLabel;
    @FXML private Label generatedIdValueLabel;
    @FXML private Button copyStaffIdBtn;

    private boolean passwordVisible = false;
    private boolean submissionInProgress = false;
    private String lastGeneratedStaffId = "";

    private AdminStaffApiClient apiClient;
    private Runnable onBack;
    private Runnable onCancel;

    @FXML
    private void initialize() {
        configureComboBoxRenderers();
        configurePasswordVisibilitySync();
        configureInputListeners();
        updatePasswordToggleTooltip();
    }

    public void setApiClient(AdminStaffApiClient apiClient) {
        this.apiClient = apiClient;
        if (this.apiClient != null) {
            reloadOptionsAsync();
        }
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

    public String getLastGeneratedStaffId() {
        return lastGeneratedStaffId;
    }

    /**
     * Loads live roles ({@code GET /auth/roles}) and active store branches
     * ({@code GET /admin/branches?active_only=true}) asynchronously without blocking JavaFX.
     */
    public void reloadOptionsAsync() {
        if (apiClient == null) {
            return;
        }
        if (roleTypeComboBox != null) {
            roleTypeComboBox.setPromptText("Loading roles...");
        }
        if (assignedBranchComboBox != null) {
            assignedBranchComboBox.setPromptText("Loading branches...");
        }

        apiClient.loadRolesAsync().whenComplete((roles, error) -> Platform.runLater(() -> {
            if (roleTypeComboBox == null) {
                return;
            }
            if (error != null) {
                roleTypeComboBox.setPromptText("Roles unavailable");
                showFeedback(resolveErrorMessage(error), true);
                return;
            }
            roleTypeComboBox.setItems(FXCollections.observableArrayList(roles == null ? List.of() : roles));
            roleTypeComboBox.setPromptText("Select role");
        }));

        apiClient.loadActiveBranchesAsync().whenComplete((branches, error) -> Platform.runLater(() -> {
            if (assignedBranchComboBox == null) {
                return;
            }
            if (error != null) {
                assignedBranchComboBox.setPromptText("Branches unavailable");
                showFeedback(resolveErrorMessage(error), true);
                return;
            }
            assignedBranchComboBox.setItems(FXCollections.observableArrayList(branches == null ? List.of() : branches));
            updateBranchLabelForRole(roleTypeComboBox != null ? roleTypeComboBox.getValue() : null);
        }));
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
        updateBranchLabelForRole(null);
        hideFeedback();
        hideGeneratedIdBanner();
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
        if (submissionInProgress) {
            return;
        }
        hideFeedback();
        hideGeneratedIdBanner();

        String rawPassword = passwordField != null ? passwordField.getText() : "";
        StaffRegistrationDraft draft = new StaffRegistrationDraft(
                roleTypeComboBox != null ? roleTypeComboBox.getValue() : null,
                fullNameField != null ? fullNameField.getText() : "",
                workEmailField != null ? workEmailField.getText() : "",
                assignedBranchComboBox != null ? assignedBranchComboBox.getValue() : null,
                rawPassword,
                rawPassword
        );

        Optional<String> validationError = draft.validateAll();
        if (validationError.isPresent()) {
            showFeedback(validationError.get(), true);
            focusFirstInvalidField(draft);
            return;
        }

        if (apiClient == null) {
            showFeedback("Backend connection is not configured. Please sign in as Admin.", true);
            return;
        }

        submissionInProgress = true;
        if (createAccountBtn != null) {
            createAccountBtn.setDisable(true);
        }

        apiClient.registerStaffAsync(draft).whenComplete((outcome, error) -> Platform.runLater(() -> {
            submissionInProgress = false;
            if (createAccountBtn != null) {
                createAccountBtn.setDisable(false);
            }
            if (error != null) {
                showFeedback(resolveErrorMessage(error), true);
                return;
            }
            handleRegistrationSuccess(outcome);
        }));
    }

    @FXML
    private void onCopyGeneratedStaffId() {
        if (lastGeneratedStaffId == null || lastGeneratedStaffId.isBlank()) {
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(lastGeneratedStaffId);
        Clipboard.getSystemClipboard().setContent(content);
        if (copyStaffIdBtn != null) {
            copyStaffIdBtn.setText("Copied!");
        }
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

    private void handleRegistrationSuccess(RegistrationOutcome outcome) {
        clearInputsAfterSuccess();
        lastGeneratedStaffId = outcome.staff().staffId();

        if (generatedIdTitleLabel != null) {
            generatedIdTitleLabel.setText(
                    "Generated Staff ID • " + outcome.staff().fullName()
                            + " (" + outcome.staff().roleName() + ")"
            );
        }
        if (generatedIdValueLabel != null) {
            generatedIdValueLabel.setText(lastGeneratedStaffId);
        }
        if (copyStaffIdBtn != null) {
            copyStaffIdBtn.setText("Copy ID");
        }
        if (generatedIdBanner != null) {
            generatedIdBanner.setVisible(true);
            generatedIdBanner.setManaged(true);
        }
        showFeedback(outcome.message(), false);
    }

    private void clearInputsAfterSuccess() {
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
        updateBranchLabelForRole(null);
    }

    private void configureComboBoxRenderers() {
        if (roleTypeComboBox != null) {
            roleTypeComboBox.setCellFactory(lv -> new ListCell<>() {
                @Override
                protected void updateItem(RoleOption item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : item.name());
                }
            });
            ListCell<RoleOption> roleButtonCell = new ListCell<>() {
                @Override
                protected void updateItem(RoleOption item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? roleTypeComboBox.getPromptText() : item.name());
                }
            };
            roleTypeComboBox.promptTextProperty().addListener((obs, oldVal, newPrompt) -> {
                if (roleTypeComboBox.getValue() == null) {
                    roleButtonCell.setText(newPrompt);
                }
            });
            roleTypeComboBox.setButtonCell(roleButtonCell);
        }

        if (assignedBranchComboBox != null) {
            assignedBranchComboBox.setCellFactory(lv -> new ListCell<>() {
                @Override
                protected void updateItem(BranchOption item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : item.displayLabel());
                }
            });
            ListCell<BranchOption> branchButtonCell = new ListCell<>() {
                @Override
                protected void updateItem(BranchOption item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? assignedBranchComboBox.getPromptText() : item.displayLabel());
                }
            };
            assignedBranchComboBox.promptTextProperty().addListener((obs, oldVal, newPrompt) -> {
                if (assignedBranchComboBox.getValue() == null) {
                    branchButtonCell.setText(newPrompt);
                }
            });
            assignedBranchComboBox.setButtonCell(branchButtonCell);
        }
    }

    private void configureInputListeners() {
        if (roleTypeComboBox != null) {
            roleTypeComboBox.valueProperty().addListener((obs, oldVal, role) -> {
                hideFeedback();
                updateBranchLabelForRole(role);
            });
        }
        if (fullNameField != null) {
            fullNameField.textProperty().addListener((obs, oldVal, val) -> hideFeedback());
        }
        if (workEmailField != null) {
            workEmailField.textProperty().addListener((obs, oldVal, val) -> hideFeedback());
        }
        if (assignedBranchComboBox != null) {
            assignedBranchComboBox.valueProperty().addListener((obs, oldVal, val) -> hideFeedback());
        }
        if (passwordField != null) {
            passwordField.textProperty().addListener((obs, oldVal, val) -> hideFeedback());
        }
    }

    private void updateBranchLabelForRole(RoleOption role) {
        if (branchLabel == null || assignedBranchComboBox == null) {
            return;
        }
        if (role == null) {
            branchLabel.setText("ASSIGNED STORE BRANCH");
            assignedBranchComboBox.setPromptText("Select store branch");
        } else if (StaffRegistrationDraft.isBranchRequiredForRole(role.code())) {
            branchLabel.setText("ASSIGNED STORE BRANCH *");
            assignedBranchComboBox.setPromptText("Select active store branch");
        } else {
            branchLabel.setText("ASSIGNED STORE BRANCH (OPTIONAL)");
            assignedBranchComboBox.setPromptText("All Branches (Head Office)");
        }
    }

    private void focusFirstInvalidField(StaffRegistrationDraft draft) {
        if (draft.validateRole().isPresent() && roleTypeComboBox != null) {
            roleTypeComboBox.requestFocus();
        } else if (draft.validateFullName().isPresent() && fullNameField != null) {
            fullNameField.requestFocus();
        } else if (draft.validateEmail().isPresent() && workEmailField != null) {
            workEmailField.requestFocus();
        } else if (draft.validateBranch().isPresent() && assignedBranchComboBox != null) {
            assignedBranchComboBox.requestFocus();
        } else if (draft.validatePassword().isPresent()) {
            TextField activePw = passwordVisible ? visiblePasswordField : passwordField;
            if (activePw != null) {
                activePw.requestFocus();
            }
        }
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

    private void showFeedback(String message, boolean isError) {
        if (feedbackLabel != null) {
            feedbackLabel.setText(message);
            feedbackLabel.getStyleClass().removeAll(FEEDBACK_ERROR_CLASS, FEEDBACK_SUCCESS_CLASS);
            feedbackLabel.getStyleClass().add(isError ? FEEDBACK_ERROR_CLASS : FEEDBACK_SUCCESS_CLASS);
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

    private void hideGeneratedIdBanner() {
        if (generatedIdBanner != null && generatedIdBanner.isVisible()) {
            generatedIdBanner.setVisible(false);
            generatedIdBanner.setManaged(false);
        }
    }

    private static String resolveErrorMessage(Throwable error) {
        Throwable cause = error;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        if (cause instanceof ApiException && cause.getMessage() != null && !cause.getMessage().isBlank()) {
            return cause.getMessage();
        }
        if (cause.getMessage() != null && !cause.getMessage().isBlank()) {
            return cause.getMessage();
        }
        return "Unable to register staff account. Please try again.";
    }
}
