package com.govipos.login;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.login.application.port.LoginAuthenticator.LoginResult;
import com.govipos.login.domain.model.LoginRequest;
import com.govipos.login.domain.model.RoleOption;
import com.govipos.login.domain.model.StaffRole;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Automated JUnit 5 tests for Function 02 — Staff ID Input Validation.
 */
class StaffIdValidationTest {

    private static final RoleOption CASHIER_ROLE = new RoleOption(3, "CASHIER", "Cashier");
    private static final List<RoleOption> SAMPLE_ROLES = List.of(
            new RoleOption(1, "ADMIN", "Admin"),
            new RoleOption(2, "BRANCH_MANAGER", "Branch Manager"),
            CASHIER_ROLE,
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
    void rejectsNullEmptyAndWhitespaceOnlyStaffIds() {
        assertEquals(
                "Please enter your Staff ID.",
                LoginRequest.forSelectedRole(CASHIER_ROLE, null, "secret123", true)
                        .validateStaffId().orElseThrow()
        );
        assertEquals(
                "Please enter your Staff ID.",
                LoginRequest.forSelectedRole(CASHIER_ROLE, "", "secret123", true)
                        .validateStaffId().orElseThrow()
        );
        assertEquals(
                "Please enter your Staff ID.",
                LoginRequest.forSelectedRole(CASHIER_ROLE, "   \t\n  ", "secret123", true)
                        .validateStaffId().orElseThrow()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"EMP 12345", "EMP- 12345", "EMP-\t12345", "EMP-12 345"})
    void rejectsStaffIdsContainingInternalWhitespace(String staffId) {
        LoginRequest request = LoginRequest.forSelectedRole(CASHIER_ROLE, staffId, "secret123", true);
        assertEquals("Staff ID cannot contain spaces.", request.validateStaffId().orElseThrow());
        assertEquals("Staff ID cannot contain spaces.", request.validate().orElseThrow());
    }

    @Test
    void rejectsStaffIdsExceedingMaxLength() {
        String overLimit = "EMP-" + "1".repeat(LoginRequest.MAX_STAFF_ID_LENGTH - 3);
        assertEquals(51, overLimit.length());

        LoginRequest request = LoginRequest.forSelectedRole(CASHIER_ROLE, overLimit, "secret123", true);
        assertEquals("Staff ID must be 50 characters or fewer.", request.validateStaffId().orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "EMP-1234",
            "EMP-123456",
            "EMP12345",
            "USR-12345",
            "EMP-12A45",
            "EMP-1234!",
            "12345"
    })
    void rejectsStaffIdsWithInvalidFormat(String staffId) {
        LoginRequest request = LoginRequest.forSelectedRole(CASHIER_ROLE, staffId, "secret123", true);
        assertEquals("Staff ID must follow the format EMP-12345.", request.validateStaffId().orElseThrow());
    }

    @Test
    void acceptsValidStaffIdsAndNormalizesTrimAndUppercase() {
        LoginRequest standard = LoginRequest.forSelectedRole(CASHIER_ROLE, "EMP-12345", "secret123", true);
        assertTrue(standard.validateStaffId().isEmpty());
        assertTrue(standard.validate().isEmpty());
        assertEquals("EMP-12345", standard.normalizedStaffId());

        LoginRequest lowercasePadded = LoginRequest.forSelectedRole(
                CASHIER_ROLE, "  emp-84021  ", "secret123", true
        );
        assertTrue(lowercasePadded.validateStaffId().isEmpty());
        assertTrue(lowercasePadded.validate().isEmpty());
        assertEquals("EMP-84021", lowercasePadded.normalizedStaffId());

        LoginRequest mixedCase = new LoginRequest(StaffRole.ADMIN, "\tEmp-00001\n", "secret123", false);
        assertTrue(mixedCase.validateStaffId().isEmpty());
        assertEquals("EMP-00001", mixedCase.normalizedStaffId());
    }

    @Test
    void controllerDisplaysStaffIdValidationErrorsAndBlocksAuthenticator() throws Exception {
        AtomicInteger authCalls = new AtomicInteger(0);
        AtomicReference<String> capturedStaffId = new AtomicReference<>();

        LoadedView view = runOnFxThreadAndReturn(() -> {
            LoadedView loaded = loadLoginView();
            loaded.controller.setRoleLoader(() -> CompletableFuture.completedFuture(SAMPLE_ROLES));
            loaded.controller.setAuthenticator(request -> {
                authCalls.incrementAndGet();
                capturedStaffId.set(request.normalizedStaffId());
                return LoginResult.success("Preview OK", request.role());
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

            combo.setValue(CASHIER_ROLE); 
            password.setText("secret123");

            // 1. Internal whitespace rejected
            staffId.setText("EMP 84021");
            signIn.fire();
            assertTrue(feedback.isVisible());
            assertEquals("Staff ID cannot contain spaces.", feedback.getText());
            assertEquals(0, authCalls.get());

            // 2. Invalid format rejected
            staffId.setText("USR-84021");
            assertFalse(feedback.isVisible());
            signIn.fire();
            assertTrue(feedback.isVisible());
            assertEquals("Staff ID must follow the format EMP-12345.", feedback.getText());
            assertEquals(0, authCalls.get());

            // 3. Valid lowercase + padded input passes and normalizes to uppercase
            staffId.setText("  emp-84021  ");
            signIn.fire();
            assertEquals(1, authCalls.get());
            assertEquals("EMP-84021", capturedStaffId.get());
            assertTrue(feedback.isVisible());
            assertEquals("Preview OK", feedback.getText());
        });
    }

    private static LoadedView loadLoginView() {
        try {
            URL fxml = StaffIdValidationTest.class.getResource("/com/govipos/login/LoginView.fxml");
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
