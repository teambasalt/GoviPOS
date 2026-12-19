package com.govipos.cashier.presentation;

import com.govipos.cashier.application.service.TransactionModeService;
import com.govipos.cashier.domain.model.Customer;
import com.govipos.cashier.domain.model.Customer.CreditTier;
import com.govipos.cashier.domain.model.SaleTransaction.TransactionMode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.util.List;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

/**
 * JavaFX Controller for Transaction Mode (V01.02):
 * - Left pane (TxModeView.fxml): Cash Sale vs. Credit Sales mode cards with right-corner active tick badges
 *   and top light-green notification strip.
 * - Center-top horizontal row (getCustomerCreditRow()): Customer Profile card (left) and Credit Profile card (right)
 *   placed side-by-side to the right of the Transaction Mode tab, matching the dashboard reference layout.
 */
public class TxModeController {

    public static final String DEFAULT_CUSTOMER_TEXT = "Customer name : Select customer";

    @FXML private HBox notificationStrip;
    @FXML private Label notificationLabel;

    @FXML private HBox cashSaleCard;
    @FXML private Label cashTitleLabel;
    @FXML private Label cashSubtitleLabel;
    @FXML private StackPane cashTickBadge;

    @FXML private HBox creditSaleCard;
    @FXML private Label creditTitleLabel;
    @FXML private Label creditSubtitleLabel;
    @FXML private StackPane creditTickBadge;

    // Horizontal side-by-side Customer Profile + Credit Profile components (mounted in center column)
    private final HBox customerCreditRow = new HBox(14.0);
    private final HBox customerProfileCard = new HBox(12.0);
    private final Label customerNameLabel = new Label(DEFAULT_CUSTOMER_TEXT);

    private final VBox creditProfileCard = new VBox(6.0);
    private final Label creditTierBadge = new Label("Bronze Tier");
    private final Label availCreditLabel = new Label("Rs. 0.00");
    private final Label repaidSummaryLabel = new Label("Repayed: Rs. 0.00 / Rs. 5,000.00 to Silver Tier");
    private final Label progressPercentLabel = new Label("0% Completed >");
    private final ProgressBar tierProgressBar = new ProgressBar(0.0);
    private final Label progressBarTierLabel = new Label("BRONZE (Rs. 5,000.00 more)");

    // Floating dropdown popup for Instagram-style customer search (5 visible rows, scrollable)
    private final Popup searchPopup = new Popup();
    private final TextField customerSearchField = new TextField();
    private final ListView<Customer> customerListView = new ListView<>();

    private CashierSessionContext sessionContext;
    private TransactionModeService txModeService;

    public void init(CashierSessionContext sessionContext, TransactionModeService txModeService) {
        this.sessionContext = sessionContext;
        this.txModeService = txModeService;

        buildSideBySideCustomerAndCreditCards();
        buildSearchPopup();

        // Live Instagram-style search filtering as cashier types
        customerSearchField.textProperty().addListener((obs, oldVal, newVal) -> refreshCustomerSearchResults(newVal));

        // React to Transaction Mode switches
        this.sessionContext.transactionModeProperty().addListener((obs, oldMode, newMode) -> {
            applyModeStyles(newMode);
            updateCreditProfileVisibility(newMode);
        });

        // React to Customer selection changes (including reset to default after a sale)
        this.sessionContext.selectedCustomerProperty().addListener((obs, oldCust, newCust) -> {
            updateCustomerAndCreditLabels(newCust);
        });

        applyModeStyles(this.sessionContext.getTransactionMode());
        updateCreditProfileVisibility(this.sessionContext.getTransactionMode());
        updateCustomerAndCreditLabels(this.sessionContext.getSelectedCustomer());
        refreshCustomerSearchResults("");
    }

    /**
     * Returns the horizontal row containing the Customer Profile card (left) and Credit Profile card (right)
     * to be mounted in the center column beside the Transaction Mode tab.
     */
    public Node getCustomerCreditRow() {
        return customerCreditRow;
    }

    private void buildSideBySideCustomerAndCreditCards() {
        customerCreditRow.setAlignment(Pos.CENTER_LEFT);
        customerCreditRow.setMaxWidth(Double.MAX_VALUE);
        customerCreditRow.setMinHeight(122.0);
        customerCreditRow.setPrefHeight(122.0);

        // 1) CUSTOMER PROFILE CARD (Left side of center top row, visible in BOTH Cash & Credit modes)
        customerProfileCard.setAlignment(Pos.CENTER_LEFT);
        customerProfileCard.setMinWidth(460.0);
        customerProfileCard.setPrefWidth(460.0);
        customerProfileCard.setMaxWidth(460.0);
        customerProfileCard.setMinHeight(122.0);
        customerProfileCard.setPrefHeight(122.0);
        customerProfileCard.setMaxHeight(122.0);
        customerProfileCard.getStyleClass().add("customer-profile-card");

        Button searchBtn = new Button("🔍");
        searchBtn.setPrefSize(38.0, 38.0);
        searchBtn.getStyleClass().add("customer-search-btn");
        searchBtn.setOnAction(e -> toggleSearchPopup());

        VBox custTextBox = new VBox(3.0);
        custTextBox.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(custTextBox, Priority.ALWAYS);
        custTextBox.getStyleClass().add("customer-text-box");
        custTextBox.setOnMouseClicked(e -> toggleSearchPopup());

        Label custHeaderLbl = new Label("CUSTOMER PROFILE");
        custHeaderLbl.getStyleClass().add("customer-header-label");
        customerNameLabel.getStyleClass().add("customer-name-label");
        customerNameLabel.setWrapText(true);
        custTextBox.getChildren().addAll(custHeaderLbl, customerNameLabel);

        Button addBtn = new Button("+");
        addBtn.setPrefSize(36.0, 36.0);
        addBtn.getStyleClass().add("customer-add-btn");
        addBtn.setOnAction(e -> openCustomerFormModal(null));

        customerProfileCard.getChildren().addAll(searchBtn, custTextBox, addBtn);

        // 2) CREDIT PROFILE CARD (Right side of center top row, visible ONLY in Credit Sales mode)
        creditProfileCard.setMinHeight(122.0);
        creditProfileCard.setPrefHeight(122.0);
        creditProfileCard.setMaxHeight(122.0);
        creditProfileCard.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(creditProfileCard, Priority.ALWAYS);
        creditProfileCard.getStyleClass().add("credit-profile-card");

        // Top row of Credit Profile: Tier Pill + "Credit Profile" + Right side "Avail. Credit" & "Rs. X,XXX.XX"
        HBox topCreditRow = new HBox(10.0);
        topCreditRow.setAlignment(Pos.CENTER_LEFT);

        creditTierBadge.getStyleClass().add("credit-tier-badge");
        Label creditTitle = new Label("Credit Profile");
        creditTitle.getStyleClass().add("credit-profile-title");

        Region topSpacer = new Region();
        HBox.setHgrow(topSpacer, Priority.ALWAYS);

        VBox availBox = new VBox(1.0);
        availBox.setAlignment(Pos.CENTER_RIGHT);
        Label availCaption = new Label("Available");
        availCaption.getStyleClass().add("credit-avail-caption");
        availCreditLabel.getStyleClass().add("credit-avail-value");
        availBox.getChildren().addAll(availCaption, availCreditLabel);

        topCreditRow.getChildren().addAll(creditTierBadge, creditTitle, topSpacer, availBox);

        // Middle row: "Repayed: Rs. 2,000 / Rs. 5,000 to Silver Tier" + "40% Completed >"
        HBox midCreditRow = new HBox(8.0);
        midCreditRow.setAlignment(Pos.CENTER_LEFT);
        repaidSummaryLabel.getStyleClass().add("credit-repaid-summary");
        Region midSpacer = new Region();
        HBox.setHgrow(midSpacer, Priority.ALWAYS);
        progressPercentLabel.getStyleClass().add("credit-progress-percent");
        progressPercentLabel.setOnMouseClicked(e -> onOpenRepaymentModal());
        midCreditRow.getChildren().addAll(repaidSummaryLabel, midSpacer, progressPercentLabel);

        // Clickable Progress Bar displaying current tier name & remaining amount to upgrade
        StackPane barContainer = new StackPane();
        barContainer.getStyleClass().add("credit-progress-container");
        barContainer.setOnMouseClicked(e -> onOpenRepaymentModal());
        tierProgressBar.setMaxWidth(Double.MAX_VALUE);
        tierProgressBar.setPrefHeight(16.0);
        tierProgressBar.getStyleClass().add("credit-progress-bar");
        progressBarTierLabel.getStyleClass().add("credit-progress-bar-label");
        barContainer.getChildren().addAll(tierProgressBar, progressBarTierLabel);

        Button payUpgradeLink = new Button("Pay Repayment & Upgrade Tier");
        payUpgradeLink.setMaxWidth(Double.MAX_VALUE);
        payUpgradeLink.setAlignment(Pos.CENTER_LEFT);
        payUpgradeLink.getStyleClass().add("credit-pay-upgrade-btn");
        payUpgradeLink.setOnAction(e -> onOpenRepaymentModal());

        creditProfileCard.getChildren().addAll(topCreditRow, midCreditRow, barContainer, payUpgradeLink);

        customerCreditRow.getChildren().addAll(customerProfileCard, creditProfileCard);
    }

    private void buildSearchPopup() {
        searchPopup.setAutoHide(true);

        VBox dropdownBox = new VBox(6.0);
        dropdownBox.setPrefWidth(460.0);
        dropdownBox.getStyleClass().add("customer-search-popup");

        customerSearchField.setPromptText("Search by customer name or phone...");
        customerSearchField.getStyleClass().add("customer-search-input");

        Button selectDefaultBtn = new Button(DEFAULT_CUSTOMER_TEXT);
        selectDefaultBtn.setMaxWidth(Double.MAX_VALUE);
        selectDefaultBtn.setAlignment(Pos.CENTER_LEFT);
        selectDefaultBtn.getStyleClass().add("customer-default-btn");
        selectDefaultBtn.setOnAction(e -> {
            if (sessionContext != null) {
                sessionContext.setSelectedCustomer(null);
            }
            searchPopup.hide();
        });

        // 5 visible rows max height (5 * 38px = 190px), scrollable for more customer records
        customerListView.setFixedCellSize(38.0);
        customerListView.setPrefHeight(190.0);
        customerListView.setMaxHeight(190.0);
        customerListView.getStyleClass().add("customer-list-view");
        configureCustomerListView();

        dropdownBox.getChildren().addAll(customerSearchField, selectDefaultBtn, customerListView);
        searchPopup.getContent().add(dropdownBox);
    }

    private void toggleSearchPopup() {
        if (searchPopup.isShowing()) {
            searchPopup.hide();
            return;
        }
        if (customerProfileCard.getScene() == null || customerProfileCard.getScene().getWindow() == null) {
            return;
        }
        customerSearchField.clear();
        refreshCustomerSearchResults("");
        Bounds bounds = customerProfileCard.localToScreen(customerProfileCard.getBoundsInLocal());
        searchPopup.show(customerProfileCard.getScene().getWindow(), bounds.getMinX(), bounds.getMaxY() + 4);
        customerSearchField.requestFocus();
    }

    @FXML
    private void onSelectCashSale() {
        if (txModeService != null && sessionContext != null) {
            txModeService.switchMode(sessionContext, TransactionMode.CASH);
        }
    }

    @FXML
    private void onSelectCreditSale() {
        if (txModeService != null && sessionContext != null) {
            txModeService.switchMode(sessionContext, TransactionMode.CREDIT);
        }
    }

    @FXML
    private void onDismissNotification() {
        notificationStrip.setVisible(false);
        notificationStrip.setManaged(false);
    }

    public void showNotificationBanner(String message) {
        notificationLabel.setText(message);
        notificationStrip.setVisible(true);
        notificationStrip.setManaged(true);
    }

    private void configureCustomerListView() {
        customerListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(Customer item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }

                HBox row = new HBox(8.0);
                row.setAlignment(Pos.CENTER_LEFT);

                Label infoLbl = new Label(item.name() + " (" + item.phone() + ")");
                infoLbl.getStyleClass().add("customer-list-item-label");
                infoLbl.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(infoLbl, Priority.ALWAYS);
                infoLbl.setOnMouseClicked(e -> {
                    sessionContext.setSelectedCustomer(item);
                    searchPopup.hide();
                });

                Button editBtn = new Button("✎");
                editBtn.getStyleClass().add("customer-list-edit-btn");
                editBtn.setOnAction(e -> {
                    e.consume();
                    searchPopup.hide();
                    openCustomerFormModal(item);
                });

                Button deleteBtn = new Button("🗑");
                deleteBtn.getStyleClass().add("customer-list-delete-btn");
                deleteBtn.setOnAction(e -> {
                    e.consume();
                    searchPopup.hide();
                    openDeleteConfirmationModal(item);
                });

                row.getChildren().addAll(infoLbl, editBtn, deleteBtn);
                setGraphic(row);
            }
        });
    }

    private void refreshCustomerSearchResults(String query) {
        if (txModeService == null) {
            return;
        }
        try {
            List<Customer> matches = txModeService.searchCustomers(query);
            customerListView.setItems(FXCollections.observableArrayList(matches));
        } catch (RuntimeException e) {
            showNotificationBanner("Failed to search customers: " + e.getMessage());
        }
    }

    /**
     * Opens the Register New Customer (or Edit Customer) popup dialog matching reference photo 1.
     */
    private void openCustomerFormModal(Customer existingCustomer) {
        boolean isEdit = existingCustomer != null;
        Stage dialog = createFramelessModal();

        VBox root = new VBox(0);
        root.setPrefWidth(440);
        root.getStyleClass().add("cashier-modal-root");

        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("cashier-modal-header");
        VBox titleBox = new VBox(2);
        Label titleLbl = new Label(isEdit ? "Edit Customer Profile" : "Register New Customer");
        titleLbl.getStyleClass().add("cashier-modal-title");
        Label subLbl = new Label("Required for Credit Sales & credit tier assignment");
        subLbl.getStyleClass().add("cashier-modal-subtitle");
        titleBox.getChildren().addAll(titleLbl, subLbl);
        HBox.setHgrow(titleBox, Priority.ALWAYS);

        Button closeBtn = new Button("✕");
        closeBtn.getStyleClass().add("cashier-modal-close-btn");
        closeBtn.setOnAction(e -> dialog.close());
        header.getChildren().addAll(titleBox, closeBtn);

        VBox form = new VBox(12);
        form.setPadding(new Insets(18, 20, 18, 20));

        Label nameTitle = new Label("Full Customer Name *");
        nameTitle.getStyleClass().add("cashier-form-label");
        TextField nameField = new TextField(isEdit ? existingCustomer.name() : "");
        nameField.setPromptText("e.g. Priyantha Jayasuriya");
        nameField.getStyleClass().add("cashier-form-input-primary");

        Label phoneTitle = new Label("Phone Number *");
        phoneTitle.getStyleClass().add("cashier-form-label");
        TextField phoneField = new TextField(isEdit ? existingCustomer.phone() : "");
        phoneField.setPromptText("e.g. +94 77 123 4567");
        phoneField.getStyleClass().add("cashier-form-input");

        Label regTitle = new Label("NIC / Farmer ID / Cooperative Reg No (Optional)");
        regTitle.getStyleClass().add("cashier-form-label");
        TextField regField = new TextField(isEdit ? existingCustomer.regNo() : "");
        regField.setPromptText("e.g. 198428503810 / AGR-PIL-842");
        regField.getStyleClass().add("cashier-form-input");

        Label errorLbl = new Label();
        errorLbl.getStyleClass().add("cashier-form-error");
        errorLbl.setVisible(false);
        errorLbl.setManaged(false);

        HBox actions = new HBox(10);
        actions.setAlignment(Pos.CENTER_RIGHT);
        Button cancelBtn = new Button("Cancel");
        cancelBtn.getStyleClass().add("cashier-btn-cancel");
        cancelBtn.setOnAction(e -> dialog.close());

        Button saveBtn = new Button(isEdit ? "✓ Save Changes" : "✓ Save & Register Customer");
        saveBtn.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(saveBtn, Priority.ALWAYS);
        saveBtn.getStyleClass().add("cashier-btn-primary");

        Runnable submitAction = () -> {
            String name = nameField.getText() != null ? nameField.getText().trim() : "";
            String phone = phoneField.getText() != null ? phoneField.getText().trim() : "";
            String regNo = regField.getText() != null ? regField.getText().trim() : "";
            if (name.isEmpty() || phone.isEmpty()) {
                errorLbl.setText("Please fill out both Customer Name and Phone Number.");
                errorLbl.setVisible(true);
                errorLbl.setManaged(true);
                return;
            }
            try {
                Customer saved = isEdit
                        ? txModeService.updateCustomer(existingCustomer, name, phone, regNo)
                        : txModeService.registerCustomer(name, phone, regNo);
                sessionContext.setSelectedCustomer(saved);
                refreshCustomerSearchResults(customerSearchField.getText());
                dialog.close();
                showNotificationBanner("new customer registered successfully");
            } catch (Exception ex) {
                errorLbl.setText("Error: " + ex.getMessage());
                errorLbl.setVisible(true);
                errorLbl.setManaged(true);
            }
        };

        saveBtn.setOnAction(e -> submitAction.run());
        root.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                submitAction.run();
            } else if (e.getCode() == KeyCode.ESCAPE) {
                dialog.close();
            }
        });

        actions.getChildren().addAll(cancelBtn, saveBtn);
        form.getChildren().addAll(nameTitle, nameField, phoneTitle, phoneField, regTitle, regField, errorLbl, actions);
        root.getChildren().addAll(header, form);

        Scene scene = new Scene(root);
        applyCashierStylesheets(scene);
        scene.setFill(Color.TRANSPARENT);
        dialog.setScene(scene);
        dialog.showAndWait();
    }

    /**
     * Opens soft-delete confirmation popup:
     * "are you sure you want to delete [customer name] customer profile?"
     */
    private void openDeleteConfirmationModal(Customer target) {
        Stage dialog = createFramelessModal();

        VBox box = new VBox(14);
        box.setPadding(new Insets(20));
        box.setPrefWidth(380);
        box.getStyleClass().add("cashier-delete-modal");

        Label msg = new Label("are you sure you want to delete " + target.name() + " customer profile?");
        msg.setWrapText(true);
        msg.getStyleClass().add("cashier-delete-msg");

        HBox buttons = new HBox(10);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        Button noBtn = new Button("No");
        noBtn.getStyleClass().add("cashier-btn-no");
        noBtn.setOnAction(e -> dialog.close());

        Button yesBtn = new Button("Yes");
        yesBtn.getStyleClass().add("cashier-btn-danger");
        yesBtn.setOnAction(e -> {
            try {
                txModeService.softDeleteCustomer(sessionContext, target.customerId());
                refreshCustomerSearchResults(customerSearchField.getText());
                dialog.close();
                showNotificationBanner("Customer profile removed (soft deleted)");
            } catch (RuntimeException ex) {
                dialog.close();
                showNotificationBanner("Delete failed: " + ex.getMessage());
            }
        });

        buttons.getChildren().addAll(noBtn, yesBtn);
        box.getChildren().addAll(msg, buttons);
        box.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                dialog.close();
            }
        });

        Scene scene = new Scene(box);
        applyCashierStylesheets(scene);
        scene.setFill(Color.TRANSPARENT);
        dialog.setScene(scene);
        dialog.showAndWait();
    }

    /**
     * Opens Customer Credit Repayment popup matching reference photo 3 when clicking the progress bar.
     */
    private void onOpenRepaymentModal() {
        Customer customer = sessionContext != null ? sessionContext.getSelectedCustomer() : null;
        if (customer == null) {
            showNotificationBanner("Please select or register a customer profile first");
            return;
        }

        Stage dialog = createFramelessModal();

        VBox root = new VBox(0);
        root.setPrefWidth(460);
        root.getStyleClass().add("cashier-modal-root");

        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("cashier-modal-header");
        VBox titleBox = new VBox(2);
        Label titleLbl = new Label("Customer Credit Repayment");
        titleLbl.getStyleClass().add("cashier-modal-title");
        Label subLbl = new Label("Settle due balances & progress tier rating");
        subLbl.getStyleClass().add("cashier-modal-subtitle");
        titleBox.getChildren().addAll(titleLbl, subLbl);
        HBox.setHgrow(titleBox, Priority.ALWAYS);

        Button closeBtn = new Button("✕");
        closeBtn.getStyleClass().add("cashier-modal-close-btn");
        closeBtn.setOnAction(e -> dialog.close());
        header.getChildren().addAll(titleBox, closeBtn);

        VBox body = new VBox(14);
        body.setPadding(new Insets(18, 20, 20, 20));

        HBox custCard = new HBox(10);
        custCard.setAlignment(Pos.CENTER_LEFT);
        custCard.getStyleClass().add("repay-customer-card");
        Label nameLbl = new Label(customer.name());
        nameLbl.getStyleClass().add("repay-customer-name");
        Label idBadge = new Label("#" + customer.customerId());
        idBadge.getStyleClass().add("repay-id-badge");
        Region spacer1 = new Region();
        HBox.setHgrow(spacer1, Priority.ALWAYS);
        Label tierPill = new Label(customer.creditTier().displayName());
        tierPill.getStyleClass().add("repay-tier-pill");
        custCard.getChildren().addAll(nameLbl, idBadge, spacer1, tierPill);

        VBox progCard = new VBox(6);
        progCard.getStyleClass().add("repay-progress-card");
        HBox progRow = new HBox();
        Label progTitle = new Label("Progression towards Next Tier");
        progTitle.getStyleClass().add("repay-progress-title");
        Region spacer2 = new Region();
        HBox.setHgrow(spacer2, Priority.ALWAYS);
        Label progVal = new Label(customer.tierProgressPercent() + "% (Rs. " + formatLkr(customer.repaidAmount())
                + " / Rs. " + formatLkr(customer.creditLimit()) + ")");
        progVal.getStyleClass().add("repay-progress-value");
        progRow.getChildren().addAll(progTitle, spacer2, progVal);
        ProgressBar modalBar = new ProgressBar(customer.tierProgressFraction());
        modalBar.setMaxWidth(Double.MAX_VALUE);
        modalBar.setPrefHeight(10);
        modalBar.getStyleClass().add("credit-progress-bar");
        progCard.getChildren().addAll(progRow, modalBar);

        BigDecimal duePrincipal = customer.repaymentsDue();
        BigDecimal feeAmount = txModeService.calculateProcessingFee(duePrincipal);
        BigDecimal totalPayable = txModeService.calculateRepaymentWithFee(duePrincipal);

        VBox feeCard = new VBox(8);
        feeCard.getStyleClass().add("repay-fee-card");

        HBox dueRow = createSummaryRow("Repayments Due", "Rs. " + formatLkr(duePrincipal), false);
        HBox feeRow = createSummaryRow("Processing & Admin Fee (5%) [Mandatory]:", "Rs. " + formatLkr(feeAmount), false);
        HBox totalRow = createSummaryRow("Total Amount Payable:", "Rs. " + formatLkr(totalPayable), true);
        feeCard.getChildren().addAll(dueRow, feeRow, totalRow);

        Label methodTitle = new Label("Select Settlement Method:");
        methodTitle.getStyleClass().add("cashier-form-label");
        ToggleGroup methodGroup = new ToggleGroup();
        RadioButton cashRadio = new RadioButton("Cash Payment");
        cashRadio.setToggleGroup(methodGroup);
        cashRadio.setSelected(true);
        cashRadio.getStyleClass().add("repay-radio-active");
        RadioButton cardRadio = new RadioButton("Debit / POS Card");
        cardRadio.setToggleGroup(methodGroup);
        cardRadio.getStyleClass().add("repay-radio");
        HBox methodRow = new HBox(20, cashRadio, cardRadio);

        HBox footerRow = new HBox();
        footerRow.setAlignment(Pos.CENTER_RIGHT);
        Button proceedBtn = new Button("Proceed Repayment (Rs. " + formatLkr(totalPayable) + ")");
        proceedBtn.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(proceedBtn, Priority.ALWAYS);
        proceedBtn.setDisable(duePrincipal.compareTo(BigDecimal.ZERO) <= 0);
        proceedBtn.getStyleClass().add("repay-proceed-btn");
        proceedBtn.setOnAction(e -> {
            try {
                Customer updated = txModeService.processRepaymentAndUpgrade(customer, duePrincipal);
                sessionContext.setSelectedCustomer(updated);
                refreshCustomerSearchResults(customerSearchField.getText());
                dialog.close();
                showNotificationBanner("Repayment of Rs. " + formatLkr(totalPayable) + " completed successfully!");
            } catch (RuntimeException ex) {
                dialog.close();
                showNotificationBanner("Repayment failed: " + ex.getMessage());
            }
        });
        footerRow.getChildren().add(proceedBtn);

        body.getChildren().addAll(custCard, progCard, feeCard, methodTitle, methodRow, footerRow);
        root.getChildren().addAll(header, body);
        root.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                dialog.close();
            }
        });

        Scene scene = new Scene(root);
        applyCashierStylesheets(scene);
        scene.setFill(Color.TRANSPARENT);
        dialog.setScene(scene);
        dialog.showAndWait();
    }

    private void applyCashierStylesheets(Scene scene) {
        scene.getStylesheets().add(getClass().getResource("/Styles/theme.css").toExternalForm());
        scene.getStylesheets().add(getClass().getResource("/Styles/cashier.css").toExternalForm());
    }

    private Stage createFramelessModal() {
        Stage dialog = new Stage(StageStyle.TRANSPARENT);
        dialog.initModality(Modality.APPLICATION_MODAL);
        if (customerProfileCard.getScene() != null && customerProfileCard.getScene().getWindow() != null) {
            dialog.initOwner(customerProfileCard.getScene().getWindow());
        }
        return dialog;
    }

    private HBox createSummaryRow(String labelText, String valueText, boolean highlight) {
        HBox row = new HBox();
        row.setAlignment(Pos.CENTER_LEFT);
        Label lbl = new Label(labelText);
        lbl.getStyleClass().add(highlight ? "repay-row-label-highlight" : "repay-row-label");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label val = new Label(valueText);
        val.getStyleClass().add(highlight ? "repay-row-value-highlight" : "repay-row-value");
        row.getChildren().addAll(lbl, spacer, val);
        return row;
    }

    private void applyModeStyles(TransactionMode mode) {
        boolean isCash = (mode == TransactionMode.CASH);

        cashSaleCard.getStyleClass().removeAll("tx-mode-card-active", "tx-mode-card-inactive");
        cashSaleCard.getStyleClass().add(isCash ? "tx-mode-card-active" : "tx-mode-card-inactive");
        cashTitleLabel.getStyleClass().removeAll("tx-mode-title-active", "tx-mode-title-inactive");
        cashTitleLabel.getStyleClass().add(isCash ? "tx-mode-title-active" : "tx-mode-title-inactive");
        cashSubtitleLabel.getStyleClass().removeAll("tx-mode-subtitle-active", "tx-mode-subtitle-inactive");
        cashSubtitleLabel.getStyleClass().add(isCash ? "tx-mode-subtitle-active" : "tx-mode-subtitle-inactive");
        cashTickBadge.setVisible(isCash);
        cashTickBadge.setManaged(isCash);

        creditSaleCard.getStyleClass().removeAll("tx-mode-card-active", "tx-mode-card-inactive");
        creditSaleCard.getStyleClass().add(isCash ? "tx-mode-card-inactive" : "tx-mode-card-active");
        creditTitleLabel.getStyleClass().removeAll("tx-mode-title-active", "tx-mode-title-inactive");
        creditTitleLabel.getStyleClass().add(isCash ? "tx-mode-title-inactive" : "tx-mode-title-active");
        creditSubtitleLabel.getStyleClass().removeAll("tx-mode-subtitle-active", "tx-mode-subtitle-inactive");
        creditSubtitleLabel.getStyleClass().add(isCash ? "tx-mode-subtitle-inactive" : "tx-mode-subtitle-active");
        creditTickBadge.setVisible(!isCash);
        creditTickBadge.setManaged(!isCash);
    }

    private void updateCreditProfileVisibility(TransactionMode mode) {
        boolean isCredit = (mode == TransactionMode.CREDIT);
        creditProfileCard.setVisible(isCredit);
        creditProfileCard.setManaged(isCredit);
    }

    private void updateCustomerAndCreditLabels(Customer customer) {
        if (customer == null) {
            customerNameLabel.setText(DEFAULT_CUSTOMER_TEXT);
            creditTierBadge.setText(CreditTier.BRONZE.displayName());
            progressPercentLabel.setText("0% Completed >");
            repaidSummaryLabel.setText("Repayed: Rs. 0.00 / Rs. 5,000.00 to Silver Tier");
            tierProgressBar.setProgress(0.0);
            progressBarTierLabel.setText("BRONZE (Rs. 5,000.00 more)");
            availCreditLabel.setText("Rs. 0.00");
            return;
        }

        customerNameLabel.setText("Customer name : " + customer.name());
        creditTierBadge.setText(customer.creditTier().displayName());
        CreditTier nextTier = TransactionModeService.upgradeTier(customer.creditTier());
        BigDecimal remainingToUpgrade = customer.remainingToUpgrade();

        progressPercentLabel.setText(customer.tierProgressPercent() + "% Completed >");
        repaidSummaryLabel.setText("Repayed: Rs. " + formatLkr(customer.repaidAmount())
                + " / Rs. " + formatLkr(customer.creditLimit())
                + " to " + nextTier.displayName());
        tierProgressBar.setProgress(customer.tierProgressFraction());
        progressBarTierLabel.setText(customer.creditTier().name()
                + " (Rs. " + formatLkr(remainingToUpgrade) + " more)");
        availCreditLabel.setText("Rs. " + formatLkr(customer.availableCredit()));
    }

    private static String formatLkr(BigDecimal amount) {
        BigDecimal safe = amount != null ? amount.setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        return new DecimalFormat("#,##0.00").format(safe);
    }
}
