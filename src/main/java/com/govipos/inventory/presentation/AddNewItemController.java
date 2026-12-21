package com.govipos.inventory.presentation;

import com.govipos.inventory.application.service.AddItemService;
import com.govipos.inventory.domain.model.Category;
import com.govipos.inventory.domain.model.Product;
import java.util.List;
import java.util.Optional;
import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/**
 * JavaFX Controller for the "Add New Inventory Item" screen.
 */
public class AddNewItemController {

    private static final List<Category> FALLBACK_CATEGORIES = List.of(
            new Category(1, "Fertilizer"),
            new Category(2, "Seed"),
            new Category(3, "Pesticide"),
            new Category(4, "Agrochemical")
    );

    @FXML private VBox addItemRoot;
    @FXML private Label statusToastLabel;

    @FXML private HBox nameInputBox;
    @FXML private TextField itemNameField;
    @FXML private Label nameErrorLabel;

    @FXML private HBox categoryInputBox;
    @FXML private ComboBox<Category> categoryComboBox;
    @FXML private Label categoryErrorLabel;

    @FXML private HBox unitInputBox;
    @FXML private ComboBox<String> unitComboBox;
    @FXML private Label unitErrorLabel;

    @FXML private HBox minQtyInputBox;
    @FXML private TextField minQuantityField;
    @FXML private Label minQtyErrorLabel;

    @FXML private HBox maxQtyInputBox;
    @FXML private TextField maxQuantityField;
    @FXML private Label maxQtyErrorLabel;

    @FXML private HBox costPriceInputBox;
    @FXML private TextField costPriceField;
    @FXML private Label costPriceErrorLabel;

    @FXML private HBox salePriceInputBox;
    @FXML private TextField salePriceField;
    @FXML private Label salePriceErrorLabel;

    @FXML private Label priceWarningLabel;

    @FXML private Button clearBtn;
    @FXML private Button saveBtn;

    private AddItemService addItemService;

    @FXML
    private void initialize() {
        if (addItemRoot != null) {
            addItemRoot.setAlignment(Pos.CENTER);
        }
        if (unitComboBox != null) {
            unitComboBox.getItems().setAll(AddItemService.ALLOWED_UNITS);
            unitComboBox.valueProperty().addListener((obs, oldV, newV) ->
                    clearFieldError(unitInputBox, unitErrorLabel));
        }
        if (categoryComboBox != null) {
            categoryComboBox.valueProperty().addListener((obs, oldV, newV) ->
                    clearFieldError(categoryInputBox, categoryErrorLabel));
        }
        setupFocusAndClearListeners(itemNameField, nameInputBox, nameErrorLabel);
        setupFocusAndClearListeners(minQuantityField, minQtyInputBox, minQtyErrorLabel);
        setupFocusAndClearListeners(maxQuantityField, maxQtyInputBox, maxQtyErrorLabel);
        setupFocusAndClearListeners(costPriceField, costPriceInputBox, costPriceErrorLabel);
        setupFocusAndClearListeners(salePriceField, salePriceInputBox, salePriceErrorLabel);

        if (costPriceField != null) {
            costPriceField.textProperty().addListener((obs, o, n) -> updatePriceWarning());
        }
        if (salePriceField != null) {
            salePriceField.textProperty().addListener((obs, o, n) -> updatePriceWarning());
        }
        playEntranceAnimation(addItemRoot);
    }

    public void init(AddItemService addItemService) {
        this.addItemService = addItemService;
        loadCategories();
    }

    private void loadCategories() {
        if (categoryComboBox == null) {
            return;
        }
        if (addItemService == null) {
            categoryComboBox.getItems().setAll(FALLBACK_CATEGORIES);
            return;
        }
        addItemService.loadCategories().whenComplete((categories, error) -> Platform.runLater(() -> {
            if (error == null && categories != null && !categories.isEmpty()) {
                categoryComboBox.getItems().setAll(categories);
            } else {
                categoryComboBox.getItems().setAll(FALLBACK_CATEGORIES);
            }
        }));
    }

    @FXML
    private void onClear() {
        resetForm();
        hideToast();
    }

    @FXML
    private void onSave() {
        clearErrors();
        hideToast();

        String rawName = itemNameField != null ? itemNameField.getText() : "";
        Category category = categoryComboBox != null ? categoryComboBox.getValue() : null;
        String unit = unitComboBox != null ? unitComboBox.getValue() : null;
        String rawMinQty = minQuantityField != null ? minQuantityField.getText() : "";
        String rawMaxQty = maxQuantityField != null ? maxQuantityField.getText() : "";
        String rawCost = costPriceField != null ? costPriceField.getText() : "";
        String rawSale = salePriceField != null ? salePriceField.getText() : "";

        String nameErr = AddItemService.validateName(rawName);
        String catErr = AddItemService.validateCategory(category);
        String unitErr = AddItemService.validateUnit(unit);
        String minErr = AddItemService.validateMinQuantity(rawMinQty);
        String maxErr = AddItemService.validateMaxQuantity(rawMaxQty, rawMinQty);
        String costErr = AddItemService.validateCostPrice(rawCost);
        String saleErr = AddItemService.validateSalePrice(rawSale);

        boolean hasError = false;
        if (nameErr != null) {
            showFieldError(nameInputBox, nameErrorLabel, nameErr);
            hasError = true;
        }
        if (catErr != null) {
            showFieldError(categoryInputBox, categoryErrorLabel, catErr);
            hasError = true;
        }
        if (unitErr != null) {
            showFieldError(unitInputBox, unitErrorLabel, unitErr);
            hasError = true;
        }
        if (minErr != null) {
            showFieldError(minQtyInputBox, minQtyErrorLabel, minErr);
            hasError = true;
        }
        if (maxErr != null) {
            showFieldError(maxQtyInputBox, maxQtyErrorLabel, maxErr);
            hasError = true;
        }
        if (costErr != null) {
            showFieldError(costPriceInputBox, costPriceErrorLabel, costErr);
            hasError = true;
        }
        if (saleErr != null) {
            showFieldError(salePriceInputBox, salePriceErrorLabel, saleErr);
            hasError = true;
        }
        if (hasError) {
            showToast("Please fix the highlighted fields.", true);
            return;
        }

        if (AddItemService.isSalePriceLowerThanCost(rawCost, rawSale)) {
            updatePriceWarning();
            if (!confirmLowerSalePrice()) {
                return;
            }
        }

        if (addItemService == null) {
            showToast("Item service is not initialized.", true);
            return;
        }

        setSubmitting(true);
        showToast("Saving item...", false);

        addItemService.registerItem(rawName, category, unit, rawMinQty, rawMaxQty, rawCost, rawSale)
                .whenComplete((saved, error) -> Platform.runLater(() -> {
                    setSubmitting(false);
                    if (error != null) {
                        Throwable cause = error.getCause() != null ? error.getCause() : error;
                        String message = cause.getMessage() != null && !cause.getMessage().isBlank()
                                ? cause.getMessage()
                                : "Could not save item. Please try again.";
                        showToast(message, true);
                    } else if (saved != null) {
                        resetForm();
                        showToast("Item saved: " + saved.name() + " (" + saved.unit() + ")", false);
                    }
                }));
    }

    private boolean confirmLowerSalePrice() {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Low Sale Price Warning");
        alert.setHeaderText("Sale price is lower than cost price");
        alert.setContentText("The entered sale price is less than the cost price. Do you want to save this item anyway?");
        Optional<ButtonType> result = alert.showAndWait();
        return result.isPresent() && result.get() == ButtonType.OK;
    }

    private void updatePriceWarning() {
        if (priceWarningLabel == null) {
            return;
        }
        String rawCost = costPriceField != null ? costPriceField.getText() : "";
        String rawSale = salePriceField != null ? salePriceField.getText() : "";
        boolean show = AddItemService.isSalePriceLowerThanCost(rawCost, rawSale);
        priceWarningLabel.setVisible(show);
        priceWarningLabel.setManaged(show);
    }

    private void resetForm() {
        if (itemNameField != null) {
            itemNameField.clear();
        }
        if (categoryComboBox != null) {
            categoryComboBox.setValue(null);
        }
        if (unitComboBox != null) {
            unitComboBox.setValue(null);
        }
        if (minQuantityField != null) {
            minQuantityField.clear();
        }
        if (maxQuantityField != null) {
            maxQuantityField.clear();
        }
        if (costPriceField != null) {
            costPriceField.clear();
        }
        if (salePriceField != null) {
            salePriceField.clear();
        }
        clearErrors();
        updatePriceWarning();
    }

    private void setSubmitting(boolean submitting) {
        if (saveBtn != null) {
            saveBtn.setDisable(submitting);
        }
        if (clearBtn != null) {
            clearBtn.setDisable(submitting);
        }
    }

    private void clearErrors() {
        clearFieldError(nameInputBox, nameErrorLabel);
        clearFieldError(categoryInputBox, categoryErrorLabel);
        clearFieldError(unitInputBox, unitErrorLabel);
        clearFieldError(minQtyInputBox, minQtyErrorLabel);
        clearFieldError(maxQtyInputBox, maxQtyErrorLabel);
        clearFieldError(costPriceInputBox, costPriceErrorLabel);
        clearFieldError(salePriceInputBox, salePriceErrorLabel);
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
