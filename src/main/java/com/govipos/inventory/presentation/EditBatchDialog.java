package com.govipos.inventory.presentation;

import com.govipos.inventory.application.service.ProductDetailsService;
import com.govipos.inventory.domain.model.BatchUpdateRequest;
import com.govipos.inventory.domain.model.ProductBatchDetail;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import javafx.geometry.Insets;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * Modal dialog for editing batch metadata (batch_no, mfg_date, expiry_date, sale_price).
 * Quantities and cost price are strictly read-only.
 */
public final class EditBatchDialog {

    private EditBatchDialog() {
    }

    public static Optional<BatchUpdateRequest> showAndWait(Window owner, ProductBatchDetail batch) {
        Dialog<BatchUpdateRequest> dialog = new Dialog<>();
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.setTitle("Edit Batch - " + batch.batchNo());
        dialog.setHeaderText("Update Batch Metadata");

        ButtonType saveBtnType = new ButtonType("Save Changes", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBtnType, ButtonType.CANCEL);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(16, 20, 12, 20));

        // Read-only context fields
        grid.add(new Label("Item Name:"), 0, 0);
        grid.add(readOnlyField(batch.itemName()), 1, 0);

        grid.add(new Label("Category:"), 0, 1);
        grid.add(readOnlyField(batch.category()), 1, 1);

        grid.add(new Label("Qty Received:"), 0, 2);
        grid.add(readOnlyField(ProductDetailsService.formatQuantity(batch.qtyReceived(), batch.unit())), 1, 2);

        grid.add(new Label("Qty Remaining:"), 0, 3);
        grid.add(readOnlyField(ProductDetailsService.formatQuantity(batch.qtyRemaining(), batch.unit())), 1, 3);

        grid.add(new Label("Cost Price (Rs.):"), 0, 4);
        grid.add(readOnlyField(batch.costPrice().toPlainString()), 1, 4);

        // Editable fields
        TextField batchNoField = new TextField(batch.batchNo());
        DatePicker mfgDatePicker = new DatePicker(batch.mfgDate());
        DatePicker expiryDatePicker = new DatePicker(batch.expiryDate());
        TextField salePriceField = new TextField(batch.salePrice().toPlainString());

        grid.add(new Label("Batch Number *:"), 0, 5);
        grid.add(batchNoField, 1, 5);

        grid.add(new Label("Mfg Date:"), 0, 6);
        grid.add(mfgDatePicker, 1, 6);

        grid.add(new Label("Expiry Date:"), 0, 7);
        grid.add(expiryDatePicker, 1, 7);

        grid.add(new Label("Sale Price (Rs.) *:"), 0, 8);
        grid.add(salePriceField, 1, 8);

        Label errorLabel = new Label();
        errorLabel.setStyle("-fx-text-fill: #B91C1C; -fx-font-weight: 600;");
        errorLabel.setWrapText(true);
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);

        VBox content = new VBox(8, grid, errorLabel);
        dialog.getDialogPane().setContent(content);

        javafx.scene.control.Button saveButton =
                (javafx.scene.control.Button) dialog.getDialogPane().lookupButton(saveBtnType);
        saveButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            String rawPrice = salePriceField.getText() == null ? "" : salePriceField.getText().trim();
            BigDecimal salePrice;
            try {
                salePrice = new BigDecimal(rawPrice);
            } catch (NumberFormatException e) {
                showError(errorLabel, "Sale price must be a valid number.");
                event.consume();
                return;
            }

            BatchUpdateRequest candidate = new BatchUpdateRequest(
                    batchNoField.getText() == null ? "" : batchNoField.getText().trim(),
                    mfgDatePicker.getValue(),
                    expiryDatePicker.getValue(),
                    salePrice
            );
            String validationError = ProductDetailsService.validateBatchUpdate(candidate);
            if (validationError != null) {
                showError(errorLabel, validationError);
                event.consume();
                return;
            }

            LocalDate oldExpiry = batch.expiryDate();
            LocalDate newExpiry = candidate.expiryDate();
            if (!Objects.equals(oldExpiry, newExpiry)) {
                Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
                confirm.initOwner(dialog.getDialogPane().getScene().getWindow());
                confirm.setTitle("Confirm Expiry Date Change");
                confirm.setHeaderText("Expiry date will be updated");
                confirm.setContentText("Change expiry date from "
                        + ProductDetailsService.formatDisplayDate(oldExpiry)
                        + " to "
                        + ProductDetailsService.formatDisplayDate(newExpiry) + "?");
                Optional<ButtonType> choice = confirm.showAndWait();
                if (choice.isEmpty() || choice.get() != ButtonType.OK) {
                    event.consume();
                }
            }
        });

        dialog.setResultConverter(btnType -> {
            if (btnType != saveBtnType) {
                return null;
            }
            return new BatchUpdateRequest(
                    batchNoField.getText().trim(),
                    mfgDatePicker.getValue(),
                    expiryDatePicker.getValue(),
                    new BigDecimal(salePriceField.getText().trim())
            );
        });

        return dialog.showAndWait();
    }

    private static TextField readOnlyField(String value) {
        TextField field = new TextField(value == null ? "" : value);
        field.setEditable(false);
        field.setFocusTraversable(false);
        field.setStyle("-fx-background-color: #F3F5F4; -fx-text-fill: #4B5563;");
        return field;
    }

    private static void showError(Label label, String msg) {
        label.setText(msg);
        label.setVisible(true);
        label.setManaged(true);
    }
}
