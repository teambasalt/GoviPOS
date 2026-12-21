package com.govipos.login.presentation;

import com.govipos.common.api.ApiException;
import com.govipos.common.api.HealthCheckResponse;
import com.govipos.login.application.port.BackendHealthChecker;
import com.govipos.login.application.port.LoginAuthenticator;
import com.govipos.login.application.port.LoginAuthenticator.LoginResult;
import com.govipos.login.domain.model.LoginRequest;
import com.govipos.login.domain.model.StaffRole;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.shape.SVGPath;

/**
 * JavaFX Controller for the GoviPOS Staff Account Login screen.
 *
 * <p>Handles role dropdown population, masked/visible password toggling,
 * remember-profile state, and client-side form validation. Authentication
 * execution is delegated to an injectable {@link LoginAuthenticator} so
 * database/backend authentication can be wired in a later milestone without
 * modifying the UI layer.
 */
public class LoginController {

    /** Eye open vector path (displayed when password is masked). */
    private static final String EYE_OPEN_SVG =
            "M1 12s4-7 11-7 11 7 11 7-4 7-11 7-11-7-11-7z M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6z";

    /** Eye crossed-out vector path (displayed when password is visible). */
    private static final String EYE_OFF_SVG =
            "M17.94 17.94A10.94 10.94 0 0 1 12 19c-7 0-11-7-11-7a21.77 21.77 0 0 1 5.06-5.94 "
                    + "M9.9 4.24A9.12 9.12 0 0 1 12 4c7 0 11 7 11 7a21.8 21.8 0 0 1-2.16 3.19 "
                    + "M14.12 14.12a3 3 0 1 1-4.24-4.24 M1 1l22 22";

    private static final String FOCUSED_WRAPPER_CLASS = "focused-wrapper";
    private static final String FEEDBACK_ERROR_CLASS = "feedback-error";
    private static final String FEEDBACK_INFO_CLASS = "feedback-info";

    @FXML private ComboBox<StaffRole> roleComboBox;
    @FXML private TextField staffIdField;
    @FXML private HBox passwordContainer;
    @FXML private PasswordField passwordField;
    @FXML private TextField visiblePasswordField;
    @FXML private Button togglePasswordButton;
    @FXML private SVGPath eyeIconPath;
    @FXML private CheckBox rememberProfileCheckBox;
    @FXML private Button signInButton;
    @FXML private Label feedbackLabel;

    private boolean passwordVisible = false;
    private LoginAuthenticator authenticator = LoginController::defaultFrontendPreviewAuth;
    private BackendHealthChecker healthChecker;

    @FXML
    private void initialize() {
        configureRoleComboBox();
        configurePasswordVisibilitySync();
        configureValidationResetListeners();
        updatePasswordToggleTooltip();
    }

    /**
     * Injects a custom {@link LoginAuthenticator} implementation (e.g., SQLite/PostgreSQL
     * authentication service in a future milestone or a test double).
     *
     * @param authenticator non-null authentication handler
     */
    public void setAuthenticator(LoginAuthenticator authenticator) {
        this.authenticator = Objects.requireNonNull(authenticator, "authenticator must not be null");
    }

    /**
     * Injects a non-blocking {@link BackendHealthChecker} used to verify backend and
     * database connectivity on startup without blocking the JavaFX UI thread.
     *
     * @param healthChecker non-null backend health checker
     */
    public void setHealthChecker(BackendHealthChecker healthChecker) {
        this.healthChecker = Objects.requireNonNull(healthChecker, "healthChecker must not be null");
    }

    /**
     * Triggers an asynchronous backend health check (Option A):
     * keeps the Login UI visually unchanged when connected, and displays a friendly inline
     * error in {@code feedbackLabel} only if the backend or PostgreSQL database is unreachable.
     */
    public void verifyBackendConnectivityAsync() {
        if (healthChecker == null) {
            return;
        }
        healthChecker.checkHealthAsync().whenComplete((HealthCheckResponse health, Throwable error) ->
                Platform.runLater(() -> {
                    if (error != null) {
                        showFeedback(resolveConnectivityErrorMessage(error), true);
                    } else if (health == null || !health.isHealthy()) {
                        showFeedback("GoviPOS backend database is currently unavailable.", true);
                    }
                })
        );
    }

    private static String resolveConnectivityErrorMessage(Throwable error) {
        Throwable cause = error;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        if (cause instanceof ApiException && cause.getMessage() != null && !cause.getMessage().isBlank()) {
            return cause.getMessage();
        }
        return "Cannot connect to GoviPOS backend server. Please ensure the backend server is running.";
    }

    /**
     * Populates the Assigned Staff Role dropdown and ensures the prompt text
     * renders cleanly when no role is selected.
     */
    private void configureRoleComboBox() {
        roleComboBox.setItems(FXCollections.observableArrayList(StaffRole.values()));
        roleComboBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(StaffRole item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(roleComboBox.getPromptText());
                } else {
                    setText(item.getDisplayName());
                }
            }
        });
    }

    /**
     * Keeps the masked {@link PasswordField} and plain-text {@link TextField} in sync
     * and applies focus styling to their shared outer container.
     */
    private void configurePasswordVisibilitySync() {
        visiblePasswordField.textProperty().bindBidirectional(passwordField.textProperty());

        passwordField.focusedProperty().addListener((obs, oldVal, focused) -> updatePasswordWrapperFocus());
        visiblePasswordField.focusedProperty().addListener((obs, oldVal, focused) -> updatePasswordWrapperFocus());
    }

    /**
     * Clears inline validation feedback as soon as the user begins correcting input.
     */
    private void configureValidationResetListeners() {
        roleComboBox.valueProperty().addListener((obs, oldVal, newVal) -> hideFeedback());
        staffIdField.textProperty().addListener((obs, oldVal, newVal) -> hideFeedback());
        passwordField.textProperty().addListener((obs, oldVal, newVal) -> hideFeedback());
    }

    private void updatePasswordWrapperFocus() {
        boolean isFocused = passwordField.isFocused() || visiblePasswordField.isFocused();
        if (isFocused) {
            if (!passwordContainer.getStyleClass().contains(FOCUSED_WRAPPER_CLASS)) {
                passwordContainer.getStyleClass().add(FOCUSED_WRAPPER_CLASS);
            }
        } else {
            passwordContainer.getStyleClass().remove(FOCUSED_WRAPPER_CLASS);
        }
    }

    /**
     * Toggles between masked password input and plain-text password visibility
     * while preserving the user's caret position.
     */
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

        eyeIconPath.setContent(passwordVisible ? EYE_OFF_SVG : EYE_OPEN_SVG);
        updatePasswordToggleTooltip();

        TextField activeField = passwordVisible ? visiblePasswordField : passwordField;
        activeField.requestFocus();
        activeField.positionCaret(Math.min(caretPosition, activeField.getText().length()));
    }

    private void updatePasswordToggleTooltip() {
        if (togglePasswordButton != null) {
            togglePasswordButton.setTooltip(new Tooltip(
                    passwordVisible ? "Hide password" : "Show password"
            ));
        }
    }

    /**
     * Handles the Sign In button click or Enter key press inside credential inputs.
     * Performs frontend validation and delegates valid requests to {@link #authenticator}.
     */
    @FXML
    private void onSignIn() {
        LoginRequest request = new LoginRequest(
                roleComboBox.getValue(),
                staffIdField.getText(),
                passwordField.getText(),
                rememberProfileCheckBox.isSelected()
        );

        Optional<String> validationError = request.validate();
        if (validationError.isPresent()) {
            showFeedback(validationError.get(), true);
            focusFirstInvalidField(request);
            return;
        }

        LoginResult result = authenticator.authenticate(request);
        showFeedback(result.message(), !result.authenticated());
    }

    private void focusFirstInvalidField(LoginRequest request) {
        if (request.role() == null) {
            roleComboBox.requestFocus();
        } else if (request.normalizedStaffId().isEmpty()) {
            staffIdField.requestFocus();
        } else if (request.password() == null || request.password().isEmpty()) {
            (passwordVisible ? visiblePasswordField : passwordField).requestFocus();
        }
    }

    private void showFeedback(String message, boolean isError) {
        feedbackLabel.setText(message);
        feedbackLabel.getStyleClass().removeAll(FEEDBACK_ERROR_CLASS, FEEDBACK_INFO_CLASS);
        feedbackLabel.getStyleClass().add(isError ? FEEDBACK_ERROR_CLASS : FEEDBACK_INFO_CLASS);
        feedbackLabel.setVisible(true);
        feedbackLabel.setManaged(true);
    }

    private void hideFeedback() {
        if (feedbackLabel.isVisible()) {
            feedbackLabel.setVisible(false);
            feedbackLabel.setManaged(false);
            feedbackLabel.setText("");
        }
    }

    /**
     * Frontend-only preview authenticator used until database/backend authentication is wired.
     */
    private static LoginResult defaultFrontendPreviewAuth(LoginRequest request) {
        String rememberNote = request.rememberProfile() ? " (Remember profile enabled)" : "";
        return LoginResult.success(
                "UI Preview: Validated " + request.normalizedStaffId()
                        + " as " + request.role().getDisplayName()
                        + rememberNote
                        + ". Backend authentication will be connected in the next phase.",
                request.role()
        );
    }
}
