package com.govipos.inventory.presentation;

import com.govipos.inventory.application.service.AddSupplierService;
import com.govipos.inventory.application.service.InventoryDashboardService;
import com.govipos.inventory.domain.model.InventoryAction;
import com.govipos.inventory.domain.model.Supplier;
import java.util.function.Consumer;
import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/**
 * JavaFX Controller for the "Add New Agricultural Supplier" screen.
 * Strict 3-field scope: Supplier Name, Supplier Address, Contact Number.
 */
public class AddNewSupplierController {

    @FXML private VBox addSupplierRoot;
    @FXML private Label statusToastLabel;

    @FXML private HBox nameInputBox;
    @FXML private TextField supplierNameField;
    @FXML private Label nameErrorLabel;

    @FXML private HBox addressInputBox;
    @FXML private TextField supplierAddressField;
    @FXML private Label addressErrorLabel;

    @FXML private HBox contactInputBox;
    @FXML private TextField contactNumberField;
    @FXML private Label contactErrorLabel;

    @FXML private Button cancelBtn;
    @FXML private Button addSupplierBtn;

    private InventorySessionContext sessionContext;
    private InventoryDashboardService dashboardService;
    private AddSupplierService addSupplierService;
    private Consumer<Supplier> onSupplierCreated;

    @FXML
    private void initialize() {
        if (addSupplierRoot != null) {
            addSupplierRoot.setAlignment(Pos.CENTER);
        }
        setupFocusAndClearListeners(supplierNameField, nameInputBox, nameErrorLabel);
        setupFocusAndClearListeners(supplierAddressField, addressInputBox, addressErrorLabel);
        setupFocusAndClearListeners(contactNumberField, contactInputBox, contactErrorLabel);
        playEntranceAnimation(addSupplierRoot);
    }

    public void init(
            InventorySessionContext sessionContext,
            InventoryDashboardService dashboardService,
            AddSupplierService addSupplierService
    ) {
        init(sessionContext, dashboardService, addSupplierService, null);
    }

    public void init(
            InventorySessionContext sessionContext,
            InventoryDashboardService dashboardService,
            AddSupplierService addSupplierService,
            Consumer<Supplier> onSupplierCreated
    ) {
        this.sessionContext = sessionContext;
        this.dashboardService = dashboardService;
        this.addSupplierService = addSupplierService;
        this.onSupplierCreated = onSupplierCreated;
    }

    @FXML
    private void onCancelAndReturn() {
        resetForm();
        if (dashboardService != null && sessionContext != null) {
            dashboardService.selectAction(sessionContext, InventoryAction.DASHBOARD);
        }
    }

    @FXML
    private void onAddSupplier() {
        clearErrors();
        hideToast();

        String rawName = supplierNameField != null ? supplierNameField.getText() : "";
        String rawAddress = supplierAddressField != null ? supplierAddressField.getText() : "";
        String rawContact = contactNumberField != null ? contactNumberField.getText() : "";

        String nameErr = AddSupplierService.validateName(rawName);
        String addrErr = AddSupplierService.validateAddress(rawAddress);
        String contactErr = AddSupplierService.validateContactNumber(rawContact);

        boolean hasError = false;
        if (nameErr != null) {
            showFieldError(nameInputBox, nameErrorLabel, nameErr);
            hasError = true;
        }
        if (addrErr != null) {
            showFieldError(addressInputBox, addressErrorLabel, addrErr);
            hasError = true;
        }
        if (contactErr != null) {
            showFieldError(contactInputBox, contactErrorLabel, contactErr);
            hasError = true;
        }
        if (hasError) {
            showToast("Please fix the highlighted fields.", true);
            return;
        }

        if (addSupplierService == null) {
            showToast("Supplier service is not initialized.", true);
            return;
        }

        setSubmitting(true);
        showToast("Saving supplier...", false);

        addSupplierService.registerSupplier(rawName, rawAddress, rawContact)
                .whenComplete((saved, error) -> Platform.runLater(() -> {
                    setSubmitting(false);
                    if (error != null) {
                        Throwable cause = error.getCause() != null ? error.getCause() : error;
                        String message = cause.getMessage() != null && !cause.getMessage().isBlank()
                                ? cause.getMessage()
                                : "Could not reach backend server.";
                        showToast(message, true);
                    } else if (saved != null) {
                        resetForm();
                        showToast("Supplier added: " + saved.supplierName() + " (" + saved.contactNumber() + ")", false);
                        if (onSupplierCreated != null) {
                            onSupplierCreated.accept(saved);
                        }
                    }
                }));
    }

    private void resetForm() {
        if (supplierNameField != null) {
            supplierNameField.clear();
        }
        if (supplierAddressField != null) {
            supplierAddressField.clear();
        }
        if (contactNumberField != null) {
            contactNumberField.clear();
        }
        clearErrors();
        hideToast();
    }

    private void setSubmitting(boolean submitting) {
        if (addSupplierBtn != null) {
            addSupplierBtn.setDisable(submitting);
        }
        if (cancelBtn != null) {
            cancelBtn.setDisable(submitting);
        }
    }

    private void clearErrors() {
        clearFieldError(nameInputBox, nameErrorLabel);
        clearFieldError(addressInputBox, addressErrorLabel);
        clearFieldError(contactInputBox, contactErrorLabel);
    }

    private static void setupFocusAndClearListeners(TextField field, HBox inputBox, Label errorLabel) {
        if (field == null || inputBox == null) {
            return;
        }
        field.focusedProperty().addListener((obs, oldVal, focused) -> {
            if (Boolean.TRUE.equals(focused)) {
                inputBox.getStyleClass().add("supplier-input-box-focused");
            } else {
                inputBox.getStyleClass().remove("supplier-input-box-focused");
            }
        });
        field.textProperty().addListener((obs, oldVal, newVal) -> clearFieldError(inputBox, errorLabel));
    }

    private static void showFieldError(HBox inputBox, Label errorLabel, String message) {
        if (inputBox != null && !inputBox.getStyleClass().contains("supplier-input-box-error")) {
            inputBox.getStyleClass().add("supplier-input-box-error");
        }
        if (errorLabel != null) {
            errorLabel.setText(message);
            errorLabel.setVisible(true);
            errorLabel.setManaged(true);
        }
    }

    private static void clearFieldError(HBox inputBox, Label errorLabel) {
        if (inputBox != null) {
            inputBox.getStyleClass().remove("supplier-input-box-error");
        }
        if (errorLabel != null) {
            errorLabel.setText("");
            errorLabel.setVisible(false);
            errorLabel.setManaged(false);
        }
    }

    private void showToast(String message, boolean isError) {
        if (statusToastLabel == null) {
            return;
        }
        statusToastLabel.setText(message);
        statusToastLabel.getStyleClass().removeAll("supplier-status-ok", "supplier-status-error");
        statusToastLabel.getStyleClass().add(isError ? "supplier-status-error" : "supplier-status-ok");
        statusToastLabel.setVisible(true);
        statusToastLabel.setManaged(true);
    }

    private void hideToast() {
        if (statusToastLabel == null) {
            return;
        }
        statusToastLabel.setVisible(false);
        statusToastLabel.setManaged(false);
    }

    private static void playEntranceAnimation(Node node) {
        if (node == null) {
            return;
        }
        node.setOpacity(0.0);
        node.setTranslateY(14.0);
        FadeTransition fade = new FadeTransition(Duration.millis(340), node);
        fade.setToValue(1.0);
        TranslateTransition slide = new TranslateTransition(Duration.millis(340), node);
        slide.setToY(0.0);
        new ParallelTransition(fade, slide).play();
    }
}
