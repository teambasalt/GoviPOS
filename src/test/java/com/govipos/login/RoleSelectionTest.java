package com.govipos.login;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.common.api.ApiException;
import com.govipos.login.domain.model.LoginRequest;
import com.govipos.login.domain.model.RoleOption;
import com.govipos.login.domain.model.StaffRole;
import com.govipos.login.presentation.LoginController;
import java.net.URL;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
 * Automated JUnit 5 tests for Function 01 — User Role Loading, Selection, and Validation.
 */
class RoleSelectionTest {

    private static final List<RoleOption> SAMPLE_ROLES = List.of(
            new RoleOption(1, "ADMIN", "Admin"),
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
    void roleOptionValidatesFieldsAndMapsKnownStaffRoles() {
        RoleOption admin = new RoleOption(1, "  ADMIN  ", "  Admin  ");
        assertEquals(1, admin.id());
        assertEquals("ADMIN", admin.code());
        assertEquals("Admin", admin.name());
        assertEquals("Admin", admin.toString());
        assertEquals(StaffRole.ADMIN, admin.toStaffRole().orElseThrow());

        RoleOption customRole = new RoleOption(9, "AUDITOR", "Auditor");
        assertTrue(customRole.toStaffRole().isEmpty());

        assertThrows(IllegalArgumentException.class, () -> new RoleOption(0, "ADMIN", "Admin"));
        assertThrows(IllegalArgumentException.class, () -> new RoleOption(1, "   ", "Admin"));
        assertThrows(IllegalArgumentException.class, () -> new RoleOption(1, "ADMIN", "   "));
    }

    @Test
    void loginRequestCapturesSelectedRoleIdAndCodeAndPreservesAllValidations() {
        LoginRequest missingRole = LoginRequest.forSelectedRole(null, "EMP-84021", "secret123", true);
        assertEquals("Please select your assigned staff role.", missingRole.validateRoleSelection().orElseThrow());
        assertEquals("Please select your assigned staff role.", missingRole.validate().orElseThrow());
        assertEquals(OptionalInt.empty(), missingRole.selectedRoleId());
        assertTrue(missingRole.selectedRoleCode().isEmpty());

        RoleOption cashier = new RoleOption(3, "CASHIER", "Cashier");

        LoginRequest missingStaffId = LoginRequest.forSelectedRole(cashier, "   ", "secret123", true);
        assertTrue(missingStaffId.validateRoleSelection().isEmpty());
        assertEquals("Please enter your Staff ID.", missingStaffId.validate().orElseThrow());

        LoginRequest missingPassword = LoginRequest.forSelectedRole(cashier, "EMP-84021", "", true);
        assertTrue(missingPassword.validateRoleSelection().isEmpty());
        assertEquals("Please enter your password.", missingPassword.validate().orElseThrow());

        LoginRequest valid = LoginRequest.forSelectedRole(cashier, " EMP-84021 ", "secret123", true);
        assertTrue(valid.validate().isEmpty());
        assertEquals(OptionalInt.of(3), valid.selectedRoleId());
        assertEquals("CASHIER", valid.selectedRoleCode().orElseThrow());
        assertEquals("Cashier", valid.roleDisplayName());
        assertEquals(StaffRole.CASHIER, valid.role());
    }

    @Test
    void controllerLoadsRolesDynamicallyAndCapturesRoleSelectionChanges() throws Exception {
        runOnFxThread(() -> {
            LoadedView view = loadLoginView();
            view.controller.setRoleLoader(() -> CompletableFuture.completedFuture(SAMPLE_ROLES));
            view.controller.loadRolesAsync();
        });

        // Drain the Platform.runLater callback queued by loadRolesAsync
        LoadedView viewHolder = runOnFxThreadAndReturn(() -> {
            LoadedView view = loadLoginView();
            view.controller.setRoleLoader(() -> CompletableFuture.completedFuture(SAMPLE_ROLES));
            view.controller.loadRolesAsync();
            return view;
        });

        runOnFxThread(() -> {
            @SuppressWarnings("unchecked")
            ComboBox<RoleOption> combo = (ComboBox<RoleOption>) viewHolder.root.lookup("#roleComboBox");
            assertFalse(combo.isDisabled());
            assertEquals(4, combo.getItems().size());
            assertEquals("Select role", combo.getPromptText());
            assertTrue(viewHolder.controller.getSelectedRole().isEmpty());

            // Select Cashier first
            combo.setValue(SAMPLE_ROLES.get(2));
            assertEquals(OptionalInt.of(3), viewHolder.controller.getSelectedRoleId());
            assertEquals("CASHIER", viewHolder.controller.getSelectedRoleCode().orElseThrow());

            // Change selection to Branch Manager
            combo.setValue(SAMPLE_ROLES.get(1));
            assertEquals(OptionalInt.of(2), viewHolder.controller.getSelectedRoleId());
            assertEquals("BRANCH_MANAGER", viewHolder.controller.getSelectedRoleCode().orElseThrow());
        });
    }

    @Test
    void controllerValidatesRoleSelectionAndPreservesStaffIdAndPasswordChecks() throws Exception {
        LoadedView view = runOnFxThreadAndReturn(() -> {
            LoadedView loaded = loadLoginView();
            loaded.controller.setRoleLoader(() -> CompletableFuture.completedFuture(SAMPLE_ROLES));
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

            // 1. Missing role selection
            signIn.fire();
            assertTrue(feedback.isVisible());
            assertEquals("Please select your assigned staff role.", feedback.getText());

            // 2. Selecting a role clears error; clicking Sign In with empty Staff ID validates Staff ID
            combo.setValue(SAMPLE_ROLES.get(0));
            assertFalse(feedback.isVisible());
            signIn.fire();
            assertTrue(feedback.isVisible());
            assertEquals("Please enter your Staff ID.", feedback.getText());

            // 3. Entering Staff ID with empty password validates password
            staffId.setText("EMP-84021");
            signIn.fire();
            assertTrue(feedback.isVisible());
            assertEquals("Please enter your password.", feedback.getText());

            // 4. All fields valid -> preview feedback includes captured role code and ID
            password.setText("secret123");
            signIn.fire();
            assertTrue(feedback.isVisible());
            assertTrue(feedback.getText().contains("code=ADMIN"));
            assertTrue(feedback.getText().contains("id=1"));
        });
    }

    @Test
    void controllerHandlesEmptyRoleListAndConnectionFailuresWithoutFreezing() throws Exception {
        // Case 1: Empty role list from backend
        LoadedView emptyView = runOnFxThreadAndReturn(() -> {
            LoadedView loaded = loadLoginView();
            loaded.controller.setRoleLoader(() -> CompletableFuture.completedFuture(List.of()));
            loaded.controller.loadRolesAsync();
            return loaded;
        });

        runOnFxThread(() -> {
            @SuppressWarnings("unchecked")
            ComboBox<RoleOption> combo = (ComboBox<RoleOption>) emptyView.root.lookup("#roleComboBox");
            Label feedback = (Label) emptyView.root.lookup("#feedbackLabel");

            assertTrue(combo.isDisabled());
            assertEquals("No roles available", combo.getPromptText());
            assertTrue(feedback.isVisible());
            assertTrue(feedback.getText().contains("No staff roles are available"));
        });

        // Case 2: Connection / HTTP 503 failure from backend
        LoadedView errorView = runOnFxThreadAndReturn(() -> {
            LoadedView loaded = loadLoginView();
            loaded.controller.setRoleLoader(() -> CompletableFuture.failedFuture(
                    ApiException.connectionError("Cannot connect to GoviPOS backend server.", null)
            ));
            loaded.controller.loadRolesAsync();
            return loaded;
        });

        runOnFxThread(() -> {
            @SuppressWarnings("unchecked")
            ComboBox<RoleOption> combo = (ComboBox<RoleOption>) errorView.root.lookup("#roleComboBox");
            Label feedback = (Label) errorView.root.lookup("#feedbackLabel");

            assertTrue(combo.isDisabled());
            assertEquals("Roles unavailable", combo.getPromptText());
            assertTrue(feedback.isVisible());
            assertEquals("Cannot connect to GoviPOS backend server.", feedback.getText());
        });
    }

    private static LoadedView loadLoginView() {
        try {
            URL fxml = RoleSelectionTest.class.getResource("/com/govipos/login/LoginView.fxml");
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
