package com.govipos.cashier.presentation;

import com.govipos.cashier.application.service.CheckoutCartService;
import com.govipos.cashier.domain.model.CartItem;
import com.govipos.cashier.domain.model.Product;
import com.govipos.cashier.domain.model.Scheme;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.util.List;
import java.util.Objects;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.fxml.FXML;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;

/**
 * JavaFX controller for the Cashier Checkout Items panel:
 * - Live product search by name, batch number, or barcode using a dropdown popup.
 * - Quantity input, duplicate-batch row merging, inline +/- and manual quantity editing.
 * - Stock &amp; scheme limit validation and row removal without deleting catalog products.
 */
public class CheckoutController {

    private static final String STATUS_OK_CLASS = "checkout-status-ok";
    private static final String STATUS_ERR_CLASS = "checkout-status-error";
    private static final String STATUS_LBL_OK_CLASS = "checkout-status-label-ok";
    private static final String STATUS_LBL_ERR_CLASS = "checkout-status-label-error";

    @FXML private VBox checkoutRoot;
    @FXML private Label catalogModeBadge;
    @FXML private Button clearCartBtn;
    @FXML private TextField productSearchField;
    @FXML private TextField quantityField;
    @FXML private Button addProductBtn;
    @FXML private HBox statusBanner;
    @FXML private Label statusLabel;
    @FXML private TableView<CartItem> checkoutTable;
    @FXML private TableColumn<CartItem, String> productCol;
    @FXML private TableColumn<CartItem, String> batchCol;
    @FXML private TableColumn<CartItem, String> qtyCol;
    @FXML private TableColumn<CartItem, String> unitPriceCol;
    @FXML private TableColumn<CartItem, String> totalPriceCol;
    @FXML private TableColumn<CartItem, String> actionCol;

    private final Popup searchPopup = new Popup();
    private final ListView<Product> searchResultsList = new ListView<>();

    private CashierSessionContext sessionContext;
    private CheckoutCartService cartService;
    private Product selectedProduct;
    private boolean updatingSearchText;

    public void init(CashierSessionContext sessionContext, CheckoutCartService cartService) {
        this.sessionContext = Objects.requireNonNull(sessionContext, "Session context is required");
        this.cartService = Objects.requireNonNull(cartService, "CheckoutCartService is required");

        configureTable();
        configureSearchPopup();
        bindSearchField();

        this.checkoutTable.setItems(this.sessionContext.getCartItems());
        this.sessionContext.getActiveSchemes().addListener(
                (ListChangeListener<Scheme>) change -> syncCartItemsWithActiveSchemes()
        );

        int catalogSize = this.cartService.searchProducts("").size();
        if (catalogModeBadge != null) {
            catalogModeBadge.setText("Catalog (" + catalogSize + " Products)");
        }
    }

    @FXML
    private void onAddSelectedOrSearched() {
        if (cartService == null || sessionContext == null) {
            return;
        }
        int qty;
        try {
            qty = parsePositiveQuantity();
        } catch (IllegalArgumentException ex) {
            showStatus(ex.getMessage(), true);
            return;
        }

        Product target = resolveTargetProduct();
        if (target == null) {
            return;
        }

        try {
            CartItem added = cartService.addProduct(
                    sessionContext.getCartItems(),
                    target,
                    qty,
                    sessionContext.getActiveSchemes()
            );
            selectedProduct = null;
            updatingSearchText = true;
            productSearchField.clear();
            updatingSearchText = false;
            quantityField.setText("1");
            searchPopup.hide();
            checkoutTable.refresh();
            showStatus("Added " + added.product().name() + " (Qty: " + added.quantity() + ")", false);
            productSearchField.requestFocus();
        } catch (RuntimeException ex) {
            showStatus(ex.getMessage(), true);
        }
    }

    @FXML
    private void onClearCart() {
        if (sessionContext == null) {
            return;
        }
        sessionContext.getCartItems().clear();
        selectedProduct = null;
        showStatus("Cleared all items from current checkout.", false);
    }

    @FXML
    private void onDismissStatus() {
        if (statusBanner != null) {
            statusBanner.setVisible(false);
            statusBanner.setManaged(false);
        }
    }

    private Product resolveTargetProduct() {
        if (selectedProduct != null) {
            return selectedProduct;
        }
        String query = productSearchField.getText() != null ? productSearchField.getText().trim() : "";
        if (query.isEmpty()) {
            showStatus("Enter a product name, batch number, or barcode to search.", true);
            return null;
        }
        var exactCode = cartService.findByCode(query);
        if (exactCode.isPresent()) {
            return exactCode.get();
        }
        List<Product> matches = cartService.searchProducts(query);
        if (matches.isEmpty()) {
            showStatus("No product found matching '" + query + "'.", true);
            return null;
        }
        if (matches.size() == 1) {
            return matches.get(0);
        }
        for (Product p : matches) {
            if (p.name().equalsIgnoreCase(query)) {
                return p;
            }
        }
        refreshSearchResults(query);
        showSearchPopup();
        showStatus("Multiple products matched '" + query + "'. Select one from the list.", false);
        return null;
    }

    private int parsePositiveQuantity() {
        String raw = quantityField.getText() != null ? quantityField.getText().trim() : "";
        if (raw.isEmpty()) {
            throw new IllegalArgumentException("Quantity is required.");
        }
        try {
            int qty = Integer.parseInt(raw);
            if (qty <= 0) {
                throw new IllegalArgumentException("Quantity must be greater than zero.");
            }
            return qty;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Enter a valid whole number for quantity.");
        }
    }

    private void bindSearchField() {
        productSearchField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (updatingSearchText) {
                return;
            }
            selectedProduct = null;
            refreshSearchResults(newVal);
            if (productSearchField.isFocused()) {
                showSearchPopup();
            }
        });

        productSearchField.setOnMouseClicked(e -> {
            refreshSearchResults(productSearchField.getText());
            showSearchPopup();
        });

        productSearchField.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.DOWN && !searchResultsList.getItems().isEmpty()) {
                if (!searchPopup.isShowing()) {
                    showSearchPopup();
                }
                searchResultsList.requestFocus();
                searchResultsList.getSelectionModel().selectFirst();
            } else if (e.getCode() == KeyCode.ESCAPE) {
                searchPopup.hide();
            } else if (e.getCode() == KeyCode.ENTER) {
                onAddSelectedOrSearched();
            }
        });
    }

    private void configureSearchPopup() {
        searchPopup.setAutoHide(true);

        VBox container = new VBox(4.0);
        container.setPrefWidth(540.0);
        container.getStyleClass().add("checkout-search-popup");

        searchResultsList.setFixedCellSize(48.0);
        searchResultsList.setPrefHeight(240.0);
        searchResultsList.setMaxHeight(240.0);
        searchResultsList.getStyleClass().add("checkout-search-list");
        searchResultsList.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(Product item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }

                HBox row = new HBox(10.0);
                row.setAlignment(Pos.CENTER_LEFT);

                VBox infoBox = new VBox(2.0);
                HBox.setHgrow(infoBox, Priority.ALWAYS);
                Label nameLbl = new Label(item.name());
                nameLbl.getStyleClass().add("checkout-popup-name");
                Label metaLbl = new Label(item.batchNo() + " • " + item.category() + " • " + item.unitLabel());
                metaLbl.getStyleClass().add("checkout-popup-meta");
                infoBox.getChildren().addAll(nameLbl, metaLbl);

                if (item.restricted()) {
                    Label restrictedBadge = new Label("Restricted");
                    restrictedBadge.getStyleClass().add("checkout-restricted-badge");
                    row.getChildren().addAll(infoBox, restrictedBadge);
                } else {
                    row.getChildren().add(infoBox);
                }

                int stock = cartService.getAvailableStock(item);
                Label stockBadge = new Label("Stock: " + stock);
                stockBadge.getStyleClass().add(stock > 0 ? "checkout-stock-badge" : "checkout-outofstock-badge");

                Label priceLbl = new Label("Rs. " + formatLkr(item.unitPrice()));
                priceLbl.getStyleClass().add("checkout-popup-price");

                row.getChildren().addAll(stockBadge, priceLbl);
                setGraphic(row);
            }
        });

        searchResultsList.setOnMouseClicked(e -> {
            Product chosen = searchResultsList.getSelectionModel().getSelectedItem();
            if (chosen != null) {
                selectAndAddFromPopup(chosen);
            }
        });

        searchResultsList.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                Product chosen = searchResultsList.getSelectionModel().getSelectedItem();
                if (chosen != null) {
                    selectAndAddFromPopup(chosen);
                }
            } else if (e.getCode() == KeyCode.ESCAPE) {
                searchPopup.hide();
                productSearchField.requestFocus();
            }
        });

        container.getChildren().add(searchResultsList);
        searchPopup.getContent().add(container);
    }

    private void selectAndAddFromPopup(Product chosen) {
        selectedProduct = chosen;
        updatingSearchText = true;
        productSearchField.setText(chosen.name());
        updatingSearchText = false;
        searchPopup.hide();
        onAddSelectedOrSearched();
    }

    private void refreshSearchResults(String query) {
        if (cartService == null) {
            return;
        }
        List<Product> matches = cartService.searchProducts(query);
        searchResultsList.setItems(FXCollections.observableArrayList(matches));
    }

    private void showSearchPopup() {
        if (productSearchField.getScene() == null || productSearchField.getScene().getWindow() == null) {
            return;
        }
        if (searchResultsList.getItems().isEmpty()) {
            searchPopup.hide();
            return;
        }
        Bounds bounds = productSearchField.localToScreen(productSearchField.getBoundsInLocal());
        if (bounds != null) {
            searchPopup.show(
                    productSearchField.getScene().getWindow(),
                    bounds.getMinX(),
                    bounds.getMaxY() + 4.0
            );
        }
    }

    private void configureTable() {
        checkoutTable.setPlaceholder(new Label("Search and select products above to add them to checkout."));

        productCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().product() != null ? data.getValue().product().name() : ""
        ));
        productCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                CartItem cartItem = getTableRow().getItem();
                Product p = cartItem.product();

                VBox box = new VBox(2.0);
                Label nameLbl = new Label(p.name());
                nameLbl.getStyleClass().add("checkout-cell-name");

                HBox badges = new HBox(6.0);
                badges.setAlignment(Pos.CENTER_LEFT);
                Label catLbl = new Label(p.category());
                catLbl.getStyleClass().add("checkout-cell-meta");
                badges.getChildren().add(catLbl);

                if (p.restricted()) {
                    Label resLbl = new Label(cartItem.approved() ? "Approved" : "Restricted");
                    resLbl.getStyleClass().add(cartItem.approved()
                            ? "checkout-approved-badge"
                            : "checkout-restricted-badge");
                    badges.getChildren().add(resLbl);
                }
                if (cartItem.appliedScheme() != null) {
                    Label schLbl = new Label(cartItem.appliedScheme().name());
                    schLbl.getStyleClass().add("checkout-scheme-pill");
                    badges.getChildren().add(schLbl);
                }

                box.getChildren().addAll(nameLbl, badges);
                setGraphic(box);
            }
        });

        batchCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                data.getValue().product() != null ? data.getValue().product().batchNo() : ""
        ));

        qtyCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(String.valueOf(data.getValue().quantity())));
        qtyCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                CartItem cartItem = getTableRow().getItem();
                String productId = cartItem.product().productId();

                Button decBtn = new Button("-");
                decBtn.getStyleClass().add("checkout-qty-step-btn");
                decBtn.setOnAction(e -> handleDecrease(productId));

                TextField manualQtyField = new TextField(String.valueOf(cartItem.quantity()));
                manualQtyField.setPrefWidth(48.0);
                manualQtyField.setAlignment(Pos.CENTER);
                manualQtyField.getStyleClass().add("checkout-table-qty-input");
                manualQtyField.setOnAction(e -> handleManualQuantityCommit(productId, manualQtyField));
                manualQtyField.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
                    if (Boolean.TRUE.equals(wasFocused) && Boolean.FALSE.equals(isFocused)) {
                        handleManualQuantityCommit(productId, manualQtyField);
                    }
                });

                Button incBtn = new Button("+");
                incBtn.getStyleClass().add("checkout-qty-step-btn");
                incBtn.setOnAction(e -> handleIncrease(productId));

                HBox box = new HBox(6.0, decBtn, manualQtyField, incBtn);
                box.setAlignment(Pos.CENTER);
                setGraphic(box);
            }
        });

        unitPriceCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(formatLkr(data.getValue().unitPrice())));
        unitPriceCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                CartItem cartItem = getTableRow().getItem();
                BigDecimal original = cartItem.product().unitPrice().setScale(2, RoundingMode.HALF_UP);
                BigDecimal effective = cartItem.unitPrice().setScale(2, RoundingMode.HALF_UP);

                VBox box = new VBox(1.0);
                box.setAlignment(Pos.CENTER_RIGHT);
                Label effLbl = new Label("Rs. " + formatLkr(effective));
                effLbl.getStyleClass().add("checkout-cell-price");
                box.getChildren().add(effLbl);

                if (effective.compareTo(original) < 0) {
                    Label origLbl = new Label("Orig: Rs. " + formatLkr(original));
                    origLbl.getStyleClass().add("checkout-cell-orig-price");
                    box.getChildren().add(origLbl);
                }
                setGraphic(box);
            }
        });

        totalPriceCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                "Rs. " + formatLkr(data.getValue().totalPrice())
        ));
        totalPriceCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                Label totalLbl = new Label(item);
                totalLbl.getStyleClass().add("checkout-cell-total");
                setGraphic(totalLbl);
                setAlignment(Pos.CENTER_RIGHT);
            }
        });

        actionCol.setCellValueFactory(data -> new ReadOnlyStringWrapper(""));
        actionCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                CartItem cartItem = getTableRow().getItem();
                Button removeBtn = new Button("✕");
                removeBtn.getStyleClass().add("checkout-remove-btn");
                removeBtn.setOnAction(e -> {
                    cartService.removeProduct(sessionContext.getCartItems(), cartItem.product().productId());
                    showStatus("Removed '" + cartItem.product().name() + "' from checkout.", false);
                });
                HBox box = new HBox(removeBtn);
                box.setAlignment(Pos.CENTER);
                setGraphic(box);
            }
        });
    }

    private void handleIncrease(String productId) {
        try {
            cartService.increaseQuantity(
                    sessionContext.getCartItems(), productId, sessionContext.getActiveSchemes()
            );
            onDismissStatus();
            checkoutTable.refresh();
        } catch (RuntimeException ex) {
            showStatus(ex.getMessage(), true);
        }
    }

    private void handleDecrease(String productId) {
        try {
            cartService.decreaseQuantity(
                    sessionContext.getCartItems(), productId, sessionContext.getActiveSchemes()
            );
            onDismissStatus();
            checkoutTable.refresh();
        } catch (RuntimeException ex) {
            showStatus(ex.getMessage(), true);
        }
    }

    private void handleManualQuantityCommit(String productId, TextField field) {
        String raw = field.getText() != null ? field.getText().trim() : "";
        CartItem current = sessionContext.getCartItems().stream()
                .filter(ci -> ci.product().productId().equals(productId))
                .findFirst()
                .orElse(null);
        if (current == null) {
            return;
        }
        try {
            int newQty = Integer.parseInt(raw);
            if (newQty == current.quantity()) {
                return;
            }
            cartService.updateQuantity(
                    sessionContext.getCartItems(), productId, newQty, sessionContext.getActiveSchemes()
            );
            onDismissStatus();
            checkoutTable.refresh();
        } catch (NumberFormatException ex) {
            field.setText(String.valueOf(current.quantity()));
            showStatus("Enter a valid positive whole number for quantity.", true);
        } catch (RuntimeException ex) {
            field.setText(String.valueOf(current.quantity()));
            showStatus(ex.getMessage(), true);
        }
    }

    private void syncCartItemsWithActiveSchemes() {
        if (cartService == null || sessionContext == null || sessionContext.getCartItems().isEmpty()) {
            return;
        }
        for (CartItem item : List.copyOf(sessionContext.getCartItems())) {
            try {
                cartService.updateQuantity(
                        sessionContext.getCartItems(),
                        item.product().productId(),
                        item.quantity(),
                        sessionContext.getActiveSchemes()
                );
            } catch (RuntimeException ignored) {
                // BillSummaryController surfaces any scheme limit conflict
            }
        }
        checkoutTable.refresh();
    }

    private void showStatus(String message, boolean isError) {
        if (statusBanner == null || statusLabel == null) {
            return;
        }
        statusLabel.setText(message);
        statusBanner.getStyleClass().removeAll(STATUS_OK_CLASS, STATUS_ERR_CLASS);
        statusLabel.getStyleClass().removeAll(STATUS_LBL_OK_CLASS, STATUS_LBL_ERR_CLASS);
        statusBanner.getStyleClass().add(isError ? STATUS_ERR_CLASS : STATUS_OK_CLASS);
        statusLabel.getStyleClass().add(isError ? STATUS_LBL_ERR_CLASS : STATUS_LBL_OK_CLASS);
        statusBanner.setVisible(true);
        statusBanner.setManaged(true);
    }

    private static String formatLkr(BigDecimal amount) {
        BigDecimal safe = amount != null ? amount.setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        return new DecimalFormat("#,##0.00").format(safe);
    }
}
