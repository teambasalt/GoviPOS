package com.govipos.login;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.common.api.ApiException;
import com.govipos.login.domain.model.CredentialVerificationResponse;
import com.govipos.login.domain.model.RoleOption;
import com.govipos.login.presentation.LoginController;
import java.net.URL;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Automated JUnit 5 + JavaFX tests for Function 04 — Staff ID and Password Verification
 * wired into {@link LoginController}.
 */
class CredentialVerificationTest {

    private static final RoleOption ADMIN_ROLE = new RoleOption(1, "ADMIN", "Admin");
    private static final List<RoleOption> SAMPLE_ROLES = List.of(
            ADMIN_ROLE,
            new RoleOption(2, "BRANCH_MANAGER", "Branch Manager"),
            new RoleOption(3, "CASHIER", "Cashier"),
            new RoleOption(4, "INVENTORY_MANAGER", "Inventory Manager")
    );

    @BeforeAll
    static void initJavaFxToolkit() throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        try {
            Platform.startup(latch::countDown);
            assertTrue(latch.await(5, TimeUnit.SECONDS), "JavaFX toolkit failed to start");
        } catch (IllegalStateException alreadyStarted) {
            // Toolkit already initialized by another test in the same JVM
        }
    }

    @Test
    void validCredentialsCallVerifierWithNormalizedStaffIdAndShowInfoMessage() throws Exception {
        AtomicReference<String> capturedStaffId = new AtomicReference<>();
        AtomicReference<String> capturedPassword = new AtomicReference<>();

        LoadedView view = runOnFxThreadAndReturn(() -> {
            LoadedView loaded = loadLoginView();
            loaded.controller.setRoleLoader(() -> CompletableFuture.completedFuture(SAMPLE_ROLES));
            loaded.controller.setCredentialVerifier((staffId, password) -> {
                capturedStaffId.set(staffId);
                capturedPassword.set(password);
                return CompletableFuture.completedFuture(
                        new CredentialVerificationResponse(
                                true,
                                staffId,
                                "Temp Admin User",
                                "ACTIVE",
                                "Staff ID, password, and active account status verified."
                        )
                );
            });
            loaded.controller.loadRolesAsync();
            return loaded;
        });

        runOnFxThread(() -> {
            @SuppressWarnings("unchecked")
            ComboBox<RoleOption> combo = (ComboBox<RoleOption>) view.root.lookup("#roleComboBox");
            TextField staffId = (TextField) view.root.lookup("#staffIdField");
            PasswordField password = (PasswordField) view.root.lookup("#passwordField");
            Button signIn = (Button) view.root.lookup("#signInButton");

            combo.setValue(ADMIN_ROLE);
            staffId.setText("  emp-00001  ");
            password.setText("AdminTemp#01");
            signIn.fire();
        });

        // Drain the Platform.runLater callback from whenComplete
        runOnFxThread(() -> {
            Button signIn = (Button) view.root.lookup("#signInButton");
            Label feedback = (Label) view.root.lookup("#feedbackLabel");

            assertEquals("EMP-00001", capturedStaffId.get());
            assertEquals("AdminTemp#01", capturedPassword.get());
            assertFalse(signIn.isDisabled());
            assertTrue(feedback.isVisible());
            assertTrue(feedback.getStyleClass().contains("feedback-info"));
            assertTrue(feedback.getText().contains("Credentials and active account status verified for EMP-00001"));
        });
    }

    @Test
    void inactiveAccount403DisplaysRejectionErrorAndBlocksSignIn() throws Exception {
        // Simulate an INACTIVE account rejected by the backend with HTTP 403 Forbidden.
        String inactiveMsg = "Your staff account is inactive. Please contact an administrator.";

        LoadedView view = runOnFxThreadAndReturn(() -> {
            LoadedView loaded = loadLoginView();
            loaded.controller.setRoleLoader(() -> CompletableFuture.completedFuture(SAMPLE_ROLES));
            loaded.controller.setCredentialVerifier((staffId, password) ->
                    CompletableFuture.failedFuture(ApiException.httpError(403, inactiveMsg))
            );
            loaded.controller.loadRolesAsync();
            return loaded;
        });

        runOnFxThread(() -> {
            @SuppressWarnings("unchecked")
            ComboBox<RoleOption> combo = (ComboBox<RoleOption>) view.root.lookup("#roleComboBox");
            TextField staffId = (TextField) view.root.lookup("#staffIdField");
            PasswordField password = (PasswordField) view.root.lookup("#passwordField");
            Button signIn = (Button) view.root.lookup("#signInButton");

            combo.setValue(SAMPLE_ROLES.get(2));
            staffId.setText("EMP-00005");
            password.setText("InactiveCashierTemp#05");
            signIn.fire();
        });

        runOnFxThread(() -> {
            Button signIn = (Button) view.root.lookup("#signInButton");
            Label feedback = (Label) view.root.lookup("#feedbackLabel");

            assertFalse(signIn.isDisabled());
            assertTrue(feedback.isVisible());
            assertTrue(feedback.getStyleClass().contains("feedback-error"));
            assertEquals(inactiveMsg, feedback.getText());
        });
    }

    @Test
    void nonActiveAccountStatusInResponseIsRejectedDefensively() throws Exception {
        // Ensure the frontend also rejects any non-ACTIVE status even if returned in a 200 payload.
        LoadedView view = runOnFxThreadAndReturn(() -> {
            LoadedView loaded = loadLoginView();
            loaded.controller.setRoleLoader(() -> CompletableFuture.completedFuture(SAMPLE_ROLES));
            loaded.controller.setCredentialVerifier((staffId, password) ->
                    CompletableFuture.completedFuture(
                            new CredentialVerificationResponse(
                                    true,
                                    staffId,
                                    "Temp Inactive Cashier",
                                    "INACTIVE",
                                    "Unexpected payload"
                            )
                    )
            );
            loaded.controller.loadRolesAsync();
            return loaded;
        });

        runOnFxThread(() -> {
            @SuppressWarnings("unchecked")
            ComboBox<RoleOption> combo = (ComboBox<RoleOption>) view.root.lookup("#roleComboBox");
            TextField staffId = (TextField) view.root.lookup("#staffIdField");
            PasswordField password = (PasswordField) view.root.lookup("#passwordField");
            Button signIn = (Button) view.root.lookup("#signInButton");

            combo.setValue(SAMPLE_ROLES.get(2));
            staffId.setText("EMP-00005");
            password.setText("InactiveCashierTemp#05");
            signIn.fire();
        });

        runOnFxThread(() -> {
            Label feedback = (Label) view.root.lookup("#feedbackLabel");

            assertTrue(feedback.isVisible());
            assertTrue(feedback.getStyleClass().contains("feedback-error"));
            assertEquals(
                    "Your staff account is not permitted to sign in. Please contact an administrator.",
                    feedback.getText()
            );
        });
    }

    @Test
    void invalidCredentials401DisplaysGenericErrorMessage() throws Exception {
        LoadedView view = runOnFxThreadAndReturn(() -> {
            LoadedView loaded = loadLoginView();
            loaded.controller.setRoleLoader(() -> CompletableFuture.completedFuture(SAMPLE_ROLES));
            loaded.controller.setCredentialVerifier((staffId, password) ->
                    CompletableFuture.failedFuture(
                            ApiException.httpError(401, "Invalid Staff ID or password")
                    )
            );
            loaded.controller.loadRolesAsync();
            return loaded;
        });

        runOnFxThread(() -> {
            @SuppressWarnings("unchecked")
            ComboBox<RoleOption> combo = (ComboBox<RoleOption>) view.root.lookup("#roleComboBox");
            TextField staffId = (TextField) view.root.lookup("#staffIdField");
            PasswordField password = (PasswordField) view.root.lookup("#passwordField");
            Button signIn = (Button) view.root.lookup("#signInButton");

            combo.setValue(ADMIN_ROLE);
            staffId.setText("EMP-00001");
            password.setText("WrongPassword!");
            signIn.fire();
        });

        runOnFxThread(() -> {
            Button signIn = (Button) view.root.lookup("#signInButton");
            Label feedback = (Label) view.root.lookup("#feedbackLabel");

            assertFalse(signIn.isDisabled());
            assertTrue(feedback.isVisible());
            assertTrue(feedback.getStyleClass().contains("feedback-error"));
            assertEquals("Invalid Staff ID or password", feedback.getText());
        });
    }

    @Test
    void clientSideValidationBlocksBackendVerificationCalls() throws Exception {
        AtomicInteger verifierCalls = new AtomicInteger(0);

        LoadedView view = runOnFxThreadAndReturn(() -> {
            LoadedView loaded = loadLoginView();
            loaded.controller.setRoleLoader(() -> CompletableFuture.completedFuture(SAMPLE_ROLES));
            loaded.controller.setCredentialVerifier((staffId, password) -> {
                verifierCalls.incrementAndGet();
                return CompletableFuture.completedFuture(
                        new CredentialVerificationResponse(true, staffId, "User", "OK")
                );
            });
            loaded.controller.loadRolesAsync();
            return loaded;
        });

        runOnFxThread(() -> {
            @SuppressWarnings("unchecked")
            ComboBox<RoleOption> combo = (ComboBox<RoleOption>) view.root.lookup("#roleComboBox");
            TextField staffId = (TextField) view.root.lookup("#staffIdField");
            PasswordField password = (PasswordField) view.root.lookup("#passwordField");
            Button signIn = (Button) view.root.lookup("#signInButton");
            Label feedback = (Label) view.root.lookup("#feedbackLabel");

            combo.setValue(ADMIN_ROLE);
            staffId.setText("BAD-ID");
            password.setText("secret123");
            signIn.fire();

            assertEquals(0, verifierCalls.get());
            assertTrue(feedback.isVisible());
            assertEquals("Staff ID must follow the format EMP-12345.", feedback.getText());
        });
    }

    private static LoadedView loadLoginView() {
        try {
            URL fxml = CredentialVerificationTest.class.getResource("/com/govipos/login/LoginView.fxml");
            FXMLLoader loader = new FXMLLoader(fxml);
            Parent root = loader.load();
            return new LoadedView(root, loader.getController());
        } catch (Exception ex) {
            throw new RuntimeException("Failed to load LoginView.fxml", ex);
        }
    }

    private static void runOnFxThread(Runnable action) throws Exception {
        runOnFxThreadAndReturn(() -> {
            action.run();
            return null;
        });
    }

    private static <T> T runOnFxThreadAndReturn(java.util.concurrent.Callable<T> action) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<T> resultRef = new AtomicReference<>();
        AtomicReference<Throwable> errorRef = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                resultRef.set(action.call());
            } catch (Throwable t) {
                errorRef.set(t);
            } finally {
                latch.countDown();
            }
        });
        assertTrue(latch.await(5, TimeUnit.SECONDS), "Timed out waiting for JavaFX thread");
        if (errorRef.get() != null) {
            if (errorRef.get() instanceof Exception ex) {
                throw ex;
            }
            throw new RuntimeException(errorRef.get());
        }
        return resultRef.get();
    }

    private record LoadedView(Parent root, LoginController controller) {}
}
