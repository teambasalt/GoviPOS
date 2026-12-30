package com.govipos.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.govipos.admin.presentation.AdminApp;
import com.govipos.admin.presentation.AdminSection;
import com.govipos.admin.presentation.AdminShellController;
import java.net.URL;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Automated JUnit 5 + JavaFX UI tests for Phase 04 Subtask 4.1 ({@link AdminShellController}).
 */
class AdminShellControllerTest {

    @BeforeAll
    static void initJavaFxToolkit() throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        try {
            Platform.startup(latch::countDown);
            assertTrue(latch.await(5, TimeUnit.SECONDS), "JavaFX toolkit failed to start");
        } catch (IllegalStateException alreadyStarted) {
            // JavaFX toolkit was already initialized by another test class
        }
    }

    @Test
    void headerMatchesSharedGoviPosDimensionsAndSidebarTogglesStrictlyViaHamburger() throws Exception {
        LoadedAdminShell loaded = runOnFxThread(AdminShellControllerTest::loadAdminShell);

        runOnFxThread(() -> {
            HBox headerBar = (HBox) loaded.root().lookup("#headerBar");
            HBox onlineBadge = (HBox) loaded.root().lookup("#onlineBadge");
            Button changeRoleBtn = (Button) loaded.root().lookup("#changeRoleBtn");
            ScrollPane sidebar = (ScrollPane) loaded.root().lookup("#sidebarWrapper");
            Button hamburgerBtn = (Button) loaded.root().lookup("#sidebarToggleBtn");

            assertNotNull(headerBar);
            assertNotNull(onlineBadge);
            assertNotNull(changeRoleBtn);
            assertNotNull(sidebar);
            assertNotNull(hamburgerBtn);

            // Header matches shared 80px GoviPOS header; Online badge & Change role stay compact (28px / 30px)
            assertEquals(80.0, headerBar.getPrefHeight(), 0.01);
            assertEquals(28.0, onlineBadge.getMaxHeight(), 0.01);
            assertEquals(30.0, changeRoleBtn.getPrefHeight(), 0.01);

            // 1. Sidebar is hidden by default
            assertFalse(loaded.controller().isSidebarVisible());
            assertFalse(sidebar.isVisible());
            assertFalse(sidebar.isManaged());

            // 2. Clicking hamburger shows the sidebar
            hamburgerBtn.fire();
            assertTrue(loaded.controller().isSidebarVisible());
            assertTrue(sidebar.isVisible());
            assertTrue(sidebar.isManaged());

            // 3. Clicking hamburger again hides the sidebar
            hamburgerBtn.fire();
            assertFalse(loaded.controller().isSidebarVisible());
            assertFalse(sidebar.isVisible());
            assertFalse(sidebar.isManaged());
            return null;
        });
    }

    @Test
    void expandableDropdownMenusAndUserAccountsNavigationSwitchSectionsCleanly() throws Exception {
        LoadedAdminShell loaded = runOnFxThread(AdminShellControllerTest::loadAdminShell);

        runOnFxThread(() -> {
            Button hamburgerBtn = (Button) loaded.root().lookup("#sidebarToggleBtn");
            Button userAccountsGroupBtn = (Button) loaded.root().lookup("#navUserAccountsGroupBtn");
            VBox userAccountsSubMenu = (VBox) loaded.root().lookup("#userAccountsSubMenu");
            Button registerStaffBtn = (Button) loaded.root().lookup("#navRegisterStaffBtn");
            Button assignRoleBtn = (Button) loaded.root().lookup("#navAssignRoleBtn");
            Button backBtn = (Button) loaded.root().lookup("#backToDashboardBtn");
            Label sectionTitle = (Label) loaded.root().lookup("#sectionTitleLabel");

            hamburgerBtn.fire();
            assertFalse(userAccountsSubMenu.isVisible());

            // Expand User Accounts dropdown -> exposes Register Staff and Assign Role
            userAccountsGroupBtn.fire();
            assertTrue(userAccountsSubMenu.isVisible());
            assertTrue(userAccountsSubMenu.isManaged());
            assertEquals("Register Staff", registerStaffBtn.getText());
            assertEquals("Assign Role", assignRoleBtn.getText());

            // Navigate to Register Staff view from sidebar -> Back/Cancel returns to Dashboard
            registerStaffBtn.fire();
            assertEquals(AdminSection.REGISTER_STAFF, loaded.controller().getActiveSection());
            assertNotNull(loaded.root().lookup("#staffRegistrationRoot"));
            Button cancelRegBtn = (Button) loaded.root().lookup("#cancelBtn");
            assertNotNull(cancelRegBtn);
            cancelRegBtn.fire();
            assertEquals(AdminSection.DASHBOARD, loaded.controller().getActiveSection());

            // Navigate to Assign Role (Staff Role & Access Management) view
            assignRoleBtn.fire();
            assertEquals(AdminSection.ASSIGN_ROLE, loaded.controller().getActiveSection());
            assertNotNull(loaded.root().lookup("#staffRoleRoot"));
            assertEquals(3, loaded.controller().getStaffRoleManagementController().getDisplayedStaffCount());

            // Search bar filters directory rows on the frontend
            javafx.scene.control.TextField searchField =
                    (javafx.scene.control.TextField) loaded.root().lookup("#staffSearchField");
            assertNotNull(searchField);
            searchField.setText("Kavinda");
            assertEquals(1, loaded.controller().getStaffRoleManagementController().getDisplayedStaffCount());
            searchField.setText("");
            assertEquals(3, loaded.controller().getStaffRoleManagementController().getDisplayedStaffCount());

            // + Add New Staff Account -> opens Staff Registration -> Back returns to Assign Role
            Button addNewStaffBtn = (Button) loaded.root().lookup("#addNewStaffBtn");
            assertNotNull(addNewStaffBtn);
            addNewStaffBtn.fire();
            assertEquals(AdminSection.REGISTER_STAFF, loaded.controller().getActiveSection());
            Button regBackBtn = (Button) loaded.root().lookup("#backBtn");
            assertNotNull(regBackBtn);
            regBackBtn.fire();
            assertEquals(AdminSection.ASSIGN_ROLE, loaded.controller().getActiveSection());

            // Back button inside Staff Role & Access Management returns to Dashboard
            Button rbacBackBtn = (Button) loaded.root().lookup("#staffRoleRoot").lookup("#backToDashboardBtn");
            assertNotNull(rbacBackBtn);
            rbacBackBtn.fire();
            assertEquals(AdminSection.DASHBOARD, loaded.controller().getActiveSection());

            // Non-RBAC placeholder section still uses sectionPlaceholderPane + backBtn
            loaded.controller().navigateToSection(AdminSection.REPORTS);
            assertEquals(AdminSection.REPORTS, loaded.controller().getActiveSection());
            assertEquals("Enterprise Reports", sectionTitle.getText());
            backBtn.fire();
            assertEquals(AdminSection.DASHBOARD, loaded.controller().getActiveSection());
            return null;
        });
    }

    @Test
    void supportsDynamicHeaderIdentityOnlineStatusAndReusableCustomSectionViews() throws Exception {
        LoadedAdminShell loaded = runOnFxThread(AdminShellControllerTest::loadAdminShell);

        runOnFxThread(() -> {
            Label profileName = (Label) loaded.root().lookup("#profileNameLabel");
            Label profileRole = (Label) loaded.root().lookup("#profileRoleLabel");
            Label onlineLabel = (Label) loaded.root().lookup("#onlineStatusLabel");
            StackPane contentHost = (StackPane) loaded.root().lookup("#workspaceContentHost");

            // Update Admin identity and online/offline state
            loaded.controller().setAdminIdentity("Kasinda Perera", "Admin", "EMP-00001");
            assertEquals("Kasinda Perera", profileName.getText());
            assertEquals("Admin", profileRole.getText());

            assertEquals("Online", onlineLabel.getText());
            loaded.controller().setOnlineStatus(false);
            assertEquals("Offline", onlineLabel.getText());
            loaded.controller().setOnlineStatus(true);
            assertEquals("Online", onlineLabel.getText());

            // Mount a custom reusable view into REGISTER_STAFF slot
            Label customRegistrationNode = new Label("Custom Registration View Mounted");
            loaded.controller().registerSectionView(AdminSection.REGISTER_STAFF, customRegistrationNode);
            loaded.controller().navigateToSection(AdminSection.REGISTER_STAFF);
            assertTrue(contentHost.getChildren().contains(customRegistrationNode));

            AtomicBoolean logoutCalled = new AtomicBoolean(false);
            loaded.controller().setOnLogoutRequested(() -> logoutCalled.set(true));
            assertFalse(logoutCalled.get());
            return null;
        });
    }

    private static LoadedAdminShell loadAdminShell() throws Exception {
        URL fxmlUrl = AdminShellControllerTest.class.getResource(AdminApp.ADMIN_SHELL_FXML);
        assertNotNull(fxmlUrl, "AdminShell.fxml resource must exist");

        FXMLLoader loader = new FXMLLoader(fxmlUrl);
        Parent root = loader.load();
        Scene scene = new Scene(root, 1366, 768);
        scene.getStylesheets().addAll(
                AdminShellControllerTest.class.getResource(AdminApp.THEME_CSS).toExternalForm(),
                AdminShellControllerTest.class.getResource(AdminApp.SHARED_BASE_CSS).toExternalForm(),
                AdminShellControllerTest.class.getResource(AdminApp.ADMIN_CSS).toExternalForm()
        );
        root.applyCss();
        root.layout();
        return new LoadedAdminShell(root, loader.getController());
    }

    private static <T> T runOnFxThread(Callable<T> action) throws Exception {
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

    private record LoadedAdminShell(Parent root, AdminShellController controller) {}
}
