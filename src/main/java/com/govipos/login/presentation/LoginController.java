package com.govipos.login.presentation;

import com.govipos.common.api.ApiException;
import com.govipos.common.api.HealthCheckResponse;
import com.govipos.common.auth.AuthSessionService;
import com.govipos.common.auth.AuthenticatedSession;
import com.govipos.login.application.port.BackendHealthChecker;
import com.govipos.login.application.port.CredentialVerifier;
import com.govipos.login.application.port.LoginAuthenticator;
import com.govipos.login.application.port.LoginAuthenticator.LoginResult;
import com.govipos.login.application.port.RoleLoader;
import com.govipos.login.domain.model.CredentialVerificationResponse;
import com.govipos.login.domain.model.LoginRequest;
import com.govipos.login.domain.model.RoleOption;
import com.govipos.login.infrastructure.RememberedProfileStore;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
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
 * <p>Handles asynchronous role dropdown loading from the backend API, role selection
 * capture ({@code id} and {@code code}), masked/visible password toggling, remember-profile
 * state, and client-side form validation.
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

    private static final String PROMPT_SELECT_ROLE = "Select role";
    private static final String PROMPT_LOADING_ROLES = "Loading roles...";
    private static final String PROMPT_NO_ROLES = "No roles available";
    private static final String PROMPT_ROLES_UNAVAILABLE = "Roles unavailable";

    private static final String EMPTY_ROLES_MESSAGE =
            "No staff roles are available in the database. Please run the role seeding script.";

    private enum RoleLoadState {
        NOT_STARTED,
        LOADING,
        LOADED,
        EMPTY,
        ERROR
    }

    @FXML private ComboBox<RoleOption> roleComboBox;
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
    private RoleLoader roleLoader;
    private CredentialVerifier credentialVerifier;
    private AuthSessionService authSessionService;
    private RememberedProfileStore rememberedProfileStore;
    private Consumer<AuthenticatedSession> onAuthenticated;
    private boolean verificationInProgress = false;
    private String pendingRememberedRoleCode = "";

    private RoleOption selectedRole;
    private RoleLoadState roleLoadState = RoleLoadState.NOT_STARTED;
    private String lastRoleLoadErrorMessage = "";

    @FXML
    private void initialize() {
        configureRoleComboBox();
        configurePasswordVisibilitySync();
        configureValidationResetListeners();
        updatePasswordToggleTooltip();
    }

    /**
     * Injects a custom {@link LoginAuthenticator} implementation.
     */
    public void setAuthenticator(LoginAuthenticator authenticator) {
        this.authenticator = Objects.requireNonNull(authenticator, "authenticator must not be null");
    }

    /**
     * Injects a non-blocking {@link BackendHealthChecker} used to verify backend and
     * database connectivity on startup without blocking the JavaFX UI thread.
     */
    public void setHealthChecker(BackendHealthChecker healthChecker) {
        this.healthChecker = Objects.requireNonNull(healthChecker, "healthChecker must not be null");
    }

    /**
     * Injects a non-blocking {@link RoleLoader} used to populate the role selector
     * dynamically from {@code GET /auth/roles}.
     */
    public void setRoleLoader(RoleLoader roleLoader) {
        this.roleLoader = Objects.requireNonNull(roleLoader, "roleLoader must not be null");
    }

    /**
     * Injects a non-blocking {@link CredentialVerifier} used to verify Staff ID and
     * password against {@code POST /auth/verify-credentials}.
     */
    public void setCredentialVerifier(CredentialVerifier credentialVerifier) {
        this.credentialVerifier = Objects.requireNonNull(
                credentialVerifier,
                "credentialVerifier must not be null"
        );
    }

    /**
     * Injects the shared {@link AuthSessionService} for live {@code POST /auth/login}
     * authentication and server-backed session creation across all four staff roles.
     */
    public void setAuthSessionService(AuthSessionService authSessionService) {
        this.authSessionService = Objects.requireNonNull(
                authSessionService,
                "authSessionService must not be null"
        );
    }

    /**
     * Injects the callback invoked after successful session authentication (e.g., {@code DashboardRouter}).
     */
    public void setOnAuthenticated(Consumer<AuthenticatedSession> onAuthenticated) {
        this.onAuthenticated = Objects.requireNonNull(
                onAuthenticated,
                "onAuthenticated must not be null"
        );
    }

    /**
     * Injects the non-sensitive local profile store for "Remember this profile" (never stores passwords).
     */
    public void setRememberedProfileStore(RememberedProfileStore rememberedProfileStore) {
        this.rememberedProfileStore = Objects.requireNonNull(
                rememberedProfileStore,
                "rememberedProfileStore must not be null"
        );
        applyRememberedProfileIfPresent();
    }

    /**
     * Displays an external status message on the login banner (e.g., after Sign Out or session expiry).
     */
    public void showStatusBanner(String message, boolean isError) {
        if (message != null && !message.isBlank()) {
            showFeedback(message.trim(), isError);
        }
    }

    /**
     * Returns the currently selected {@link RoleOption}, if one is chosen.
     */
    public Optional<RoleOption> getSelectedRole() {
        return Optional.ofNullable(selectedRole);
    }

    /**
     * Returns the database ID of the currently selected role for future authentication.
     */
    public OptionalInt getSelectedRoleId() {
        return selectedRole == null ? OptionalInt.empty() : OptionalInt.of(selectedRole.id());
    }

    /**
     * Returns the unique code (e.g., {@code ADMIN}, {@code CASHIER}) of the selected role.
     */
    public Optional<String> getSelectedRoleCode() {
        return selectedRole == null ? Optional.empty() : Optional.of(selectedRole.code());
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
                        showFeedback(resolveBackendErrorMessage(error), true);
                    } else if (health == null || !health.isHealthy()) {
                        showFeedback("GoviPOS backend database is currently unavailable.", true);
                    }
                })
        );
    }

    /**
     * Fetches staff roles asynchronously from the backend API and updates the role dropdown
     * on the JavaFX Application Thread without freezing the UI.
     */
    public void loadRolesAsync() {
        if (roleLoader == null) {
            return;
        }

        roleLoadState = RoleLoadState.LOADING;
        selectedRole = null;
        roleComboBox.getSelectionModel().clearSelection();
        roleComboBox.getItems().clear();
        roleComboBox.setDisable(true);
        roleComboBox.setPromptText(PROMPT_LOADING_ROLES);

        // Update the JavaFX dropdown on the UI thread when the background API request finishes.
        roleLoader.loadRolesAsync().whenComplete((List<RoleOption> roles, Throwable error) ->
                Platform.runLater(() -> applyLoadedRoles(roles, error))
        );
    }

    private void applyLoadedRoles(List<RoleOption> roles, Throwable error) {
        if (error != null) {
            roleLoadState = RoleLoadState.ERROR;
            lastRoleLoadErrorMessage = resolveBackendErrorMessage(error);
            roleComboBox.getItems().clear();
            roleComboBox.setDisable(true);
            roleComboBox.setPromptText(PROMPT_ROLES_UNAVAILABLE);
            showFeedback(lastRoleLoadErrorMessage, true);
            return;
        }

        if (roles == null || roles.isEmpty()) {
            roleLoadState = RoleLoadState.EMPTY;
            lastRoleLoadErrorMessage = EMPTY_ROLES_MESSAGE;
            roleComboBox.getItems().clear();
            roleComboBox.setDisable(true);
            roleComboBox.setPromptText(PROMPT_NO_ROLES);
            showFeedback(EMPTY_ROLES_MESSAGE, true);
            return;
        }

        roleLoadState = RoleLoadState.LOADED;
        lastRoleLoadErrorMessage = "";
        roleComboBox.setItems(FXCollections.observableArrayList(roles));
        roleComboBox.setPromptText(PROMPT_SELECT_ROLE);
        roleComboBox.setDisable(false);
        selectPendingRememberedRoleIfLoaded();
    }

    private static String resolveBackendErrorMessage(Throwable error) {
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
     * Configures cell rendering for dynamic {@link RoleOption} items and keeps the closed
     * dropdown prompt synchronized across loading, ready, empty, and error states.
     */
    private void configureRoleComboBox() {
        roleComboBox.setItems(FXCollections.observableArrayList());
        roleComboBox.setCellFactory(listView -> new ListCell<>() {
            @Override
            protected void updateItem(RoleOption item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.name());
            }
        });

        ListCell<RoleOption> buttonCell = new ListCell<>() {
            @Override
            protected void updateItem(RoleOption item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(roleComboBox.getPromptText());
                } else {
                    setText(item.name());
                }
            }
        };
        roleComboBox.promptTextProperty().addListener((obs, oldPrompt, newPrompt) -> {
            if (roleComboBox.getValue() == null) {
                buttonCell.setText(newPrompt);
            }
        });
        roleComboBox.setButtonCell(buttonCell);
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
     * Captures role selection changes and clears inline validation feedback when the user edits inputs.
     */
    private void configureValidationResetListeners() {
        // Store the newly selected role (id + code) and clear any previous error banner.
        roleComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            selectedRole = newVal;
            hideFeedback();
        });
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
     * Preserves full role, Staff ID, and password validation before invoking {@link #authenticator}.
     */
    @FXML
    private void onSignIn() {
        if (verificationInProgress) {
            return;
        }
        if (roleLoadState == RoleLoadState.LOADING) {
            showFeedback("Staff roles are still loading. Please wait a moment.", true);
            return;
        }
        if (roleLoadState == RoleLoadState.EMPTY) {
            showFeedback(EMPTY_ROLES_MESSAGE, true);
            return;
        }
        if (roleLoadState == RoleLoadState.ERROR) {
            showFeedback(lastRoleLoadErrorMessage, true);
            return;
        }

        LoginRequest request = LoginRequest.forSelectedRole(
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

        if (authSessionService != null) {
            verificationInProgress = true;
            signInButton.setDisable(true);
            authSessionService.authenticateAndStartSessionAsync(request)
                    .whenComplete((session, error) -> Platform.runLater(
                            () -> handleSessionLoginResult(session, error, request)
                    ));
            return;
        }

        if (credentialVerifier != null) {
            String selectedRoleCode = request.selectedRoleCode().orElse("");
            verificationInProgress = true;
            signInButton.setDisable(true);
            credentialVerifier
                    .verifyCredentialsAsync(
                            request.normalizedStaffId(),
                            request.password(),
                            selectedRoleCode
                    )
                    .whenComplete((response, error) -> Platform.runLater(
                            () -> handleCredentialVerificationResult(response, error, selectedRoleCode)
                    ));
            return;
        }

        LoginResult result = authenticator.authenticate(request);
        showFeedback(result.message(), !result.authenticated());
    }

    private void handleCredentialVerificationResult(
            CredentialVerificationResponse response,
            Throwable error,
            String selectedRoleCode
    ) {
        verificationInProgress = false;
        signInButton.setDisable(false);

        if (error != null) {
            Throwable cause = error;
            while (cause instanceof CompletionException && cause.getCause() != null) {
                cause = cause.getCause();
            }
            if (cause instanceof ApiException apiEx && apiEx.getStatusCode() == 401) { // Show a generic error message when Staff ID or password is incorrect.
                showFeedback("Invalid Staff ID or password", true);
                (passwordVisible ? visiblePasswordField : passwordField).requestFocus();
                return;
            }
            if (cause instanceof ApiException apiEx && apiEx.getStatusCode() == 403) { // Block sign-in and show the backend message when status is non-active or role does not match.
                String rejectionMessage = (apiEx.getMessage() != null && !apiEx.getMessage().isBlank())
                        ? apiEx.getMessage()
                        : "Your staff account is not permitted to sign in. Please contact an administrator.";
                showFeedback(rejectionMessage, true);
                return;
            }
            showFeedback(resolveBackendErrorMessage(error), true);
            return;
        }

        if (response == null || !response.verified()) {
            showFeedback("Invalid Staff ID or password", true);
            return;
        }

        // Allow only ACTIVE staff accounts to move forward.
        if (!response.isActive()) {
            showFeedback(
                    "Your staff account is not permitted to sign in. Please contact an administrator.",
                    true
            );
            return;
        }

        // Confirm the verified role matches the selected role before showing the dashboard redirect preview.
        if (!response.hasVerifiedRole(selectedRoleCode)) {
            showFeedback("Selected role does not match the role assigned to your staff account.", true);
            return;
        }

        // Display the temporary role-based login success message without navigating or creating a session yet.
        showFeedback(response.loginSuccessMessage(), false);
    }

    private void handleSessionLoginResult(
            AuthenticatedSession session,
            Throwable error,
            LoginRequest request
    ) {
        verificationInProgress = false;
        signInButton.setDisable(false);

        if (error != null) {
            Throwable cause = unwrapCompletionException(error);
            if (cause instanceof ApiException apiEx && apiEx.getStatusCode() == 401) {
                showFeedback("Invalid Staff ID or password", true);
                (passwordVisible ? visiblePasswordField : passwordField).requestFocus();
                return;
            }
            if (cause instanceof ApiException apiEx && apiEx.getStatusCode() == 403) {
                String rejectionMessage = (apiEx.getMessage() != null && !apiEx.getMessage().isBlank())
                        ? apiEx.getMessage()
                        : "Your staff account is not permitted to sign in. Please contact an administrator.";
                showFeedback(rejectionMessage, true);
                return;
            }
            if (cause instanceof SecurityException || cause instanceof IllegalArgumentException) {
                String msg = cause.getMessage();
                showFeedback(
                        (msg != null && !msg.isBlank()) ? msg : "Unable to authorize this staff session.",
                        true
                );
                return;
            }
            showFeedback(resolveBackendErrorMessage(error), true);
            return;
        }

        if (session == null || !session.hasAccessToken()) {
            showFeedback("Invalid Staff ID or password", true);
            return;
        }

        // Persist or clear non-sensitive remembered profile (Staff ID + role code only; never password).
        if (rememberedProfileStore != null) {
            if (request.rememberProfile()) {
                rememberedProfileStore.save(session.staffId(), session.roleCode());
            } else {
                rememberedProfileStore.clear();
            }
        }

        // Clear password from input controls immediately after authentication.
        passwordField.clear();
        visiblePasswordField.clear();

        String successMessage = !session.message().isBlank()
                ? session.message()
                : "Login successful. Redirecting to " + session.roleName() + " Dashboard.";
        showFeedback(successMessage, false);

        if (onAuthenticated != null) {
            try {
                onAuthenticated.accept(session);
            } catch (RuntimeException routingError) {
                String msg = routingError.getMessage();
                showFeedback(
                        (msg != null && !msg.isBlank())
                                ? msg
                                : "Unable to open the assigned dashboard.",
                        true
                );
            }
        }
    }

    private void applyRememberedProfileIfPresent() {
        if (rememberedProfileStore == null) {
            return;
        }
        rememberedProfileStore.load().ifPresent(profile -> {
            if (staffIdField != null && !profile.staffId().isBlank()) {
                staffIdField.setText(profile.staffId());
            }
            if (rememberProfileCheckBox != null) {
                rememberProfileCheckBox.setSelected(true);
            }
            pendingRememberedRoleCode = profile.roleCode();
            selectPendingRememberedRoleIfLoaded();
        });
    }

    private void selectPendingRememberedRoleIfLoaded() {
        if (pendingRememberedRoleCode == null
                || pendingRememberedRoleCode.isBlank()
                || roleComboBox == null
                || roleComboBox.getItems() == null
                || roleComboBox.getItems().isEmpty()) {
            return;
        }
        for (RoleOption option : roleComboBox.getItems()) {
            if (option.code().equalsIgnoreCase(pendingRememberedRoleCode)) {
                roleComboBox.setValue(option);
                pendingRememberedRoleCode = "";
                return;
            }
        }
    }

    private static Throwable unwrapCompletionException(Throwable error) {
        Throwable current = error;
        while (current instanceof CompletionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private void focusFirstInvalidField(LoginRequest request) {
        if (request.validateRoleSelection().isPresent()) {
            roleComboBox.requestFocus();
        } else if (request.validateStaffId().isPresent()) {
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
        String roleDetails = request.selectedRole() != null
                ? request.roleDisplayName()
                        + " [code=" + request.selectedRole().code()
                        + ", id=" + request.selectedRole().id() + "]"
                : request.roleDisplayName();
        return LoginResult.success(
                "UI Preview: Validated " + request.normalizedStaffId()
                        + " as " + roleDetails
                        + rememberNote
                        + ". Backend authentication will be connected in the next phase.",
                request.role()
        );
    }
}
