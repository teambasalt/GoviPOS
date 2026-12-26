package com.govipos.inventory.presentation;

import com.govipos.inventory.application.service.GrnService;
import com.govipos.inventory.application.service.InventoryDashboardService;
import com.govipos.inventory.domain.model.GrnItem;
import com.govipos.inventory.domain.model.GrnResult;
import com.govipos.inventory.domain.model.InventoryAction;
import com.govipos.inventory.domain.model.ProductSummary;
import com.govipos.inventory.domain.model.Supplier;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

/**
 * JavaFX Controller for the Goods Received Note (GRN) Entry screen.
 */
public class GrnEntryController {

    private static final DecimalFormat MONEY_FMT = new DecimalFormat("#,##0.00");

    @FXML private VBox grnRoot;
    @FXML private Label statusToastLabel;

    @FXML private TextField grnNoField;
    @FXML private ComboBox<Supplier> supplierComboBox;
    @FXML private TextField invoiceNoField;
    @FXML private DatePicker receivedDatePicker;

    @FXML private VBox itemFormCard;
    @FXML private ComboBox<ProductSummary> productComboBox;
    @FXML private TextField batchNoField;
    @FXML private DatePicker mfgDatePicker;
    @FXML private DatePicker expiryDatePicker;
    @FXML private TextField qtyField;
    @FXML private Label unitSuffixLabel;
    @FXML private TextField costPriceField;
    @FXML private TextField salePriceField;
    @FXML private Label markupBadgeLabel;
    @FXML private Label lineTotalLabel;
    @FXML private Button addItemBtn;
    @FXML private Label itemErrorLabel;
    @FXML private Label itemWarningLabel;

    @FXML private TableView<GrnItem> itemsTable;
    @FXML private TableColumn<GrnItem, String> colProduct;
    @FXML private TableColumn<GrnItem, String> colBatch;
    @FXML private TableColumn<GrnItem, String> colDates;
    @FXML private TableColumn<GrnItem, String> colQty;
    @FXML private TableColumn<GrnItem, String> colCost;
    @FXML private TableColumn<GrnItem, String> colSale;
    @FXML private TableColumn<GrnItem, String> colTotal;
    @FXML private TableColumn<GrnItem, Void> colActions;

    @FXML private Label itemsCountLabel;
    @FXML private Label grandTotalLabel;
    @FXML private Button printBtn;
    @FXML private Button submitGrnBtn;

    private final ObservableList<ProductSummary> allProducts = FXCollections.observableArrayList();
    private final FilteredList<ProductSummary> filteredProducts = new FilteredList<>(allProducts, p -> true);
    private final ObservableList<GrnItem> addedItems = FXCollections.observableArrayList();

    private InventorySessionContext sessionContext;
    private InventoryDashboardService dashboardService;
    private GrnService grnService;
    private Runnable onOpenAddSupplierAction;
    private Runnable onOpenAddItemAction;

    private int editingIndex = -1;
    private GrnResult savedResult;
    private boolean updatingProductEditor = false;

    @FXML
    private void initialize() {
        if (receivedDatePicker != null) {
            receivedDatePicker.setValue(LocalDate.now());
        }
        setupSupplierCombo();
        setupSearchableProductCombo();
        setupTable();
        setupLiveCalculations();
        setupEnterKeyHandler();
        updateTotals();
    }

    public void init(
            InventorySessionContext sessionContext,
            InventoryDashboardService dashboardService,
            GrnService grnService,
            Runnable onOpenAddSupplierAction,
            Runnable onOpenAddItemAction
    ) {
        this.sessionContext = sessionContext;
        this.dashboardService = dashboardService;
        this.grnService = grnService;
        this.onOpenAddSupplierAction = onOpenAddSupplierAction;
        this.onOpenAddItemAction = onOpenAddItemAction;
        refreshReferenceData();
    }

    public void refreshReferenceData() {
        if (grnService == null) {
            return;
        }
        grnService.loadSuppliers().whenComplete((suppliers, err) -> Platform.runLater(() -> {
            if (err == null && suppliers != null && supplierComboBox != null) {
                Supplier prev = supplierComboBox.getValue();
                supplierComboBox.getItems().setAll(suppliers);
                if (prev != null) {
                    suppliers.stream()
                            .filter(s -> s.id().equals(prev.id()))
                            .findFirst()
                            .ifPresent(supplierComboBox::setValue);
                }
            } else if (err != null) {
                showToast("Could not load suppliers from server.", true);
            }
        }));

        grnService.loadActiveProducts().whenComplete((products, err) -> Platform.runLater(() -> {
            if (err == null && products != null) {
                ProductSummary prev = productComboBox != null ? productComboBox.getValue() : null;
                allProducts.setAll(products);
                if (prev != null && productComboBox != null) {
                    products.stream()
                            .filter(p -> p.id() == prev.id())
                            .findFirst()
                            .ifPresent(productComboBox::setValue);
                }
            } else if (err != null) {
                showToast("Could not load active products from server.", true);
            }
        }));
    }

    private void setupSupplierCombo() {
        if (supplierComboBox == null) {
            return;
        }
        supplierComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(Supplier s) {
                return s == null ? "" : s.supplierName();
            }

            @Override
            public Supplier fromString(String string) {
                return null;
            }
        });
    }

    private void setupSearchableProductCombo() {
        if (productComboBox == null) {
            return;
        }
        productComboBox.setItems(filteredProducts);
        productComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(ProductSummary p) {
                return p == null ? "" : p.toString();
            }

            @Override
            public ProductSummary fromString(String text) {
                if (text == null || text.isBlank()) {
                    return null;
                }
                return allProducts.stream()
                        .filter(p -> p.toString().equalsIgnoreCase(text.trim())
                                || p.name().equalsIgnoreCase(text.trim()))
                        .findFirst()
                        .orElse(null);
            }
        });

        productComboBox.getEditor().textProperty().addListener((obs, oldText, newText) -> {
            if (updatingProductEditor) {
                return;
            }
            String query = newText == null ? "" : newText.trim().toLowerCase();
            filteredProducts.setPredicate(p ->
                    query.isEmpty() || p.name().toLowerCase().contains(query));
            if (!query.isEmpty() && productComboBox.isFocused() && !productComboBox.isShowing()) {
                productComboBox.show();
            }
        });

        productComboBox.valueProperty().addListener((obs, oldVal, selected) -> {
            if (selected != null) {
                updatingProductEditor = true;
                productComboBox.getEditor().setText(selected.toString());
                updatingProductEditor = false;

                if (unitSuffixLabel != null) {
                    unitSuffixLabel.setText(selected.unit());
                }
                if (editingIndex < 0) {
                    if (costPriceField != null) {
                        costPriceField.setText(selected.costPrice().toPlainString());
                    }
                    if (salePriceField != null) {
                        salePriceField.setText(selected.salePrice().toPlainString());
                    }
                }
                updateLiveCalculationsAndWarnings();
            }
        });
    }

    private void setupTable() {
        if (itemsTable == null) {
            return;
        }
        itemsTable.setItems(addedItems);
        itemsTable.setPlaceholder(new Label("No items added yet. Use the form above to add batches."));

        colProduct.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().product().name()));
        colBatch.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().batchNo()));
        colDates.setCellValueFactory(c -> {
            GrnItem item = c.getValue();
            String mfg = item.mfgDate() == null ? "-" : item.mfgDate().toString();
            String exp = item.expiryDate() == null ? "-" : item.expiryDate().toString();
            return new SimpleStringProperty("M: " + mfg + " | E: " + exp);
        });
        colQty.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().qtyReceived().stripTrailingZeros().toPlainString()
                        + " " + c.getValue().product().unit()));
        colCost.setCellValueFactory(c -> new SimpleStringProperty(MONEY_FMT.format(c.getValue().costPrice())));
        colSale.setCellValueFactory(c -> new SimpleStringProperty(
                MONEY_FMT.format(c.getValue().salePrice())
                        + " (+" + c.getValue().markupPercent().toPlainString() + "%)"));
        colTotal.setCellValueFactory(c -> new SimpleStringProperty(MONEY_FMT.format(c.getValue().lineTotal())));

        colActions.setCellFactory(col -> new TableCell<>() {
            private final Button editBtn = new Button("Edit");
            private final Button delBtn = new Button("Del");
            private final HBox box = new HBox(6.0, editBtn, delBtn);

            {
                box.setAlignment(Pos.CENTER);
                editBtn.getStyleClass().add("grn-table-edit-btn");
                delBtn.getStyleClass().add("grn-table-del-btn");
                editBtn.setOnAction(e -> startEditItem(getIndex()));
                delBtn.setOnAction(e -> deleteItem(getIndex()));
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : box);
            }
        });
    }

    private void setupLiveCalculations() {
        if (qtyField != null) {
            qtyField.textProperty().addListener((o, a, b) -> updateLiveCalculationsAndWarnings());
        }
        if (costPriceField != null) {
            costPriceField.textProperty().addListener((o, a, b) -> updateLiveCalculationsAndWarnings());
        }
        if (salePriceField != null) {
            salePriceField.textProperty().addListener((o, a, b) -> updateLiveCalculationsAndWarnings());
        }
    }

    private void setupEnterKeyHandler() {
        if (itemFormCard != null) {
            itemFormCard.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
                if (event.getCode() == KeyCode.ENTER) {
                    event.consume();
                    onAddOrUpdateItem();
                }
            });
        }
    }

    private void updateLiveCalculationsAndWarnings() {
        BigDecimal qty = GrnService.parseDecimal(qtyField != null ? qtyField.getText() : "");
        BigDecimal cost = GrnService.parseDecimal(costPriceField != null ? costPriceField.getText() : "");
        BigDecimal sale = GrnService.parseDecimal(salePriceField != null ? salePriceField.getText() : "");

        if (lineTotalLabel != null) {
            lineTotalLabel.setText("Rs. " + MONEY_FMT.format(GrnService.calculateLineTotal(qty, cost)));
        }
        if (markupBadgeLabel != null) {
            BigDecimal markup = GrnService.calculateMarkupPercent(cost, sale);
            markupBadgeLabel.setText("MARKUP: " + markup.toPlainString() + "%");
        }

        List<String> warnings = new ArrayList<>();
        if (GrnService.isSaleLowerThanCost(cost, sale)) {
            warnings.add("Sale price is lower than unit cost.");
        }
        ProductSummary product = productComboBox != null ? productComboBox.getValue() : null;
        if (product != null && qty != null && qty.compareTo(BigDecimal.ZERO) > 0) {
            List<GrnItem> others = new ArrayList<>(addedItems);
            if (editingIndex >= 0 && editingIndex < others.size()) {
                others.remove(editingIndex);
            }
            if (GrnService.wouldExceedMaxQuantity(product, others, qty)) {
                warnings.add("Branch stock after this GRN will exceed max quantity ("
                        + product.maxQuantity().stripTrailingZeros().toPlainString()
                        + " " + product.unit() + ").");
            }
        }

        if (itemWarningLabel != null) {
            if (warnings.isEmpty()) {
                itemWarningLabel.setVisible(false);
                itemWarningLabel.setManaged(false);
            } else {
                itemWarningLabel.setText("Warning: " + String.join(" ", warnings));
                itemWarningLabel.setVisible(true);
                itemWarningLabel.setManaged(true);
            }
        }
    }

    @FXML
    private void onOpenAddSupplier() {
        if (onOpenAddSupplierAction != null) {
            onOpenAddSupplierAction.run();
        } else if (dashboardService != null && sessionContext != null) {
            dashboardService.selectAction(sessionContext, InventoryAction.ADD_NEW_SUPPLIER);
        }
    }

    @FXML
    private void onOpenAddItem() {
        if (onOpenAddItemAction != null) {
            onOpenAddItemAction.run();
        } else if (dashboardService != null && sessionContext != null) {
            dashboardService.selectAction(sessionContext, InventoryAction.ADD_NEW_ITEM);
        }
    }

    @FXML
    private void onAddOrUpdateItem() {
        hideItemError();

        ProductSummary product = productComboBox != null ? productComboBox.getValue() : null;
        String batchNo = batchNoField != null ? batchNoField.getText() : "";
        LocalDate mfgDate = mfgDatePicker != null ? mfgDatePicker.getValue() : null;
        LocalDate expiryDate = expiryDatePicker != null ? expiryDatePicker.getValue() : null;
        String rawQty = qtyField != null ? qtyField.getText() : "";
        String rawCost = costPriceField != null ? costPriceField.getText() : "";
        String rawSale = salePriceField != null ? salePriceField.getText() : "";

        String err = GrnService.validateProduct(product);
        if (err == null) err = GrnService.validateBatchNo(batchNo);
        if (err == null) err = GrnService.validateDates(mfgDate, expiryDate);
        if (err == null) err = GrnService.validatePositiveDecimal(rawQty, "Quantity");
        if (err == null) err = GrnService.validatePositiveDecimal(rawCost, "Unit Cost");
        if (err == null) err = GrnService.validatePositiveDecimal(rawSale, "Unit Sale Price");

        if (err != null) {
            showItemError(err);
            return;
        }

        GrnItem item = new GrnItem(
                product,
                batchNo.trim(),
                mfgDate,
                expiryDate,
                GrnService.parseDecimal(rawQty),
                GrnService.parseDecimal(rawCost),
                GrnService.parseDecimal(rawSale)
        );

        if (editingIndex >= 0 && editingIndex < addedItems.size()) {
            addedItems.set(editingIndex, item);
            editingIndex = -1;
            if (addItemBtn != null) {
                addItemBtn.setText("+ Add Item [Enter]");
            }
        } else {
            addedItems.add(item);
        }

        clearItemForm();
        updateTotals();
    }

    private void startEditItem(int index) {
        if (index < 0 || index >= addedItems.size()) {
            return;
        }
        GrnItem item = addedItems.get(index);
        editingIndex = index;

        if (productComboBox != null) {
            productComboBox.setValue(item.product());
        }
        if (batchNoField != null) {
            batchNoField.setText(item.batchNo());
        }
        if (mfgDatePicker != null) {
            mfgDatePicker.setValue(item.mfgDate());
        }
        if (expiryDatePicker != null) {
            expiryDatePicker.setValue(item.expiryDate());
        }
        if (qtyField != null) {
            qtyField.setText(item.qtyReceived().toPlainString());
        }
        if (costPriceField != null) {
            costPriceField.setText(item.costPrice().toPlainString());
        }
        if (salePriceField != null) {
            salePriceField.setText(item.salePrice().toPlainString());
        }
        if (addItemBtn != null) {
            addItemBtn.setText("✓ Update Item [Enter]");
        }
        updateLiveCalculationsAndWarnings();
    }

    private void deleteItem(int index) {
        if (index < 0 || index >= addedItems.size()) {
            return;
        }
        addedItems.remove(index);
        if (editingIndex == index) {
            editingIndex = -1;
            clearItemForm();
            if (addItemBtn != null) {
                addItemBtn.setText("+ Add Item [Enter]");
            }
        }
        updateTotals();
    }

    @FXML
    private void onSubmitGrn() {
        hideToast();
        Supplier supplier = supplierComboBox != null ? supplierComboBox.getValue() : null;
        String invoiceNo = invoiceNoField != null ? invoiceNoField.getText() : "";
        LocalDate receivedDate = receivedDatePicker != null ? receivedDatePicker.getValue() : null;

        String err = GrnService.validateSupplier(supplier);
        if (err == null) err = GrnService.validateInvoiceNo(invoiceNo);
        if (err == null) err = GrnService.validateReceivedDate(receivedDate);
        if (err == null && addedItems.isEmpty()) {
            err = "Please add at least one item before submitting.";
        }

        if (err != null) {
            showToast(err, true);
            return;
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Confirm GRN Submission");
        confirm.setHeaderText("Submit Goods Received Note?");
        confirm.setContentText("Supplier: " + supplier.supplierName()
                + "\nInvoice No: " + invoiceNo.trim()
                + "\nItems: " + addedItems.size()
                + "\nGrand Total: Rs. " + MONEY_FMT.format(GrnService.calculateGrandTotal(addedItems)));
        Optional<ButtonType> choice = confirm.showAndWait();
        if (choice.isEmpty() || choice.get() != ButtonType.OK) {
            return;
        }

        if (grnService == null) {
            showToast("GRN service is not initialized.", true);
            return;
        }

        if (submitGrnBtn != null) {
            submitGrnBtn.setDisable(true);
        }
        showToast("Submitting GRN...", false);

        grnService.submitGrn(supplier, invoiceNo, receivedDate, List.copyOf(addedItems))
                .whenComplete((result, error) -> Platform.runLater(() -> {
                    if (error != null) {
                        if (submitGrnBtn != null) {
                            submitGrnBtn.setDisable(false);
                        }
                        Throwable cause = error.getCause() != null ? error.getCause() : error;
                        String msg = cause.getMessage() != null && !cause.getMessage().isBlank()
                                ? cause.getMessage()
                                : "Could not save GRN. Please try again.";
                        showToast(msg, true);
                    } else if (result != null) {
                        savedResult = result;
                        if (grnNoField != null) {
                            grnNoField.setText(result.grnNo());
                        }
                        if (printBtn != null) {
                            printBtn.setDisable(false);
                        }
                        showToast("GRN saved successfully: " + result.grnNo(), false);
                        refreshReferenceData();
                    }
                }));
    }

    @FXML
    private void onPrint() {
        if (savedResult == null) {
            return;
        }
        StringBuilder receipt = new StringBuilder();
        receipt.append("GoviPOS - Goods Received Note\n");
        receipt.append("GRN No: ").append(savedResult.grnNo()).append("\n");
        receipt.append("Invoice No: ").append(savedResult.invoiceNo()).append("\n");
        receipt.append("Received Date: ").append(savedResult.receivedDate()).append("\n");
        receipt.append("----------------------------------------\n");
        for (GrnItem item : addedItems) {
            receipt.append(item.product().name())
                    .append(" | Batch: ").append(item.batchNo())
                    .append(" | Qty: ").append(item.qtyReceived()).append(" ").append(item.product().unit())
                    .append(" | Total: Rs. ").append(MONEY_FMT.format(item.lineTotal()))
                    .append("\n");
        }
        receipt.append("----------------------------------------\n");
        receipt.append("Grand Total: Rs. ").append(MONEY_FMT.format(GrnService.calculateGrandTotal(addedItems)));

        Alert printPreview = new Alert(Alert.AlertType.INFORMATION);
        printPreview.setTitle("Print GRN - " + savedResult.grnNo());
        printPreview.setHeaderText("GRN Summary (" + savedResult.grnNo() + ")");
        TextArea area = new TextArea(receipt.toString());
        area.setEditable(false);
        area.setPrefColumnCount(48);
        area.setPrefRowCount(12);
        printPreview.getDialogPane().setContent(area);
        printPreview.showAndWait();
    }

    @FXML
    private void onClearAll() {
        savedResult = null;
        editingIndex = -1;
        if (grnNoField != null) grnNoField.setText("Auto (B01)");
        if (supplierComboBox != null) supplierComboBox.setValue(null);
        if (invoiceNoField != null) invoiceNoField.clear();
        if (receivedDatePicker != null) receivedDatePicker.setValue(LocalDate.now());
        addedItems.clear();
        clearItemForm();
        updateTotals();
        if (printBtn != null) printBtn.setDisable(true);
        if (submitGrnBtn != null) submitGrnBtn.setDisable(false);
        hideToast();
    }

    private void clearItemForm() {
        if (productComboBox != null) {
            updatingProductEditor = true;
            productComboBox.setValue(null);
            productComboBox.getEditor().clear();
            filteredProducts.setPredicate(p -> true);
            updatingProductEditor = false;
        }
        if (batchNoField != null) batchNoField.clear();
        if (mfgDatePicker != null) mfgDatePicker.setValue(null);
        if (expiryDatePicker != null) expiryDatePicker.setValue(null);
        if (qtyField != null) qtyField.clear();
        if (unitSuffixLabel != null) unitSuffixLabel.setText("unit");
        if (costPriceField != null) costPriceField.clear();
        if (salePriceField != null) salePriceField.clear();
        hideItemError();
        updateLiveCalculationsAndWarnings();
    }

    private void updateTotals() {
        if (itemsCountLabel != null) {
            itemsCountLabel.setText(addedItems.size() + (addedItems.size() == 1 ? " item added" : " items added"));
        }
        if (grandTotalLabel != null) {
            grandTotalLabel.setText("Rs. " + MONEY_FMT.format(GrnService.calculateGrandTotal(addedItems)));
        }
    }

    private void showItemError(String message) {
        if (itemErrorLabel != null) {
            itemErrorLabel.setText(message);
            itemErrorLabel.setVisible(true);
            itemErrorLabel.setManaged(true);
        }
    }

    private void hideItemError() {
        if (itemErrorLabel != null) {
            itemErrorLabel.setText("");
            itemErrorLabel.setVisible(false);
            itemErrorLabel.setManaged(false);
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
        if (statusToastLabel != null) {
            statusToastLabel.setVisible(false);
            statusToastLabel.setManaged(false);
        }
    }
}
