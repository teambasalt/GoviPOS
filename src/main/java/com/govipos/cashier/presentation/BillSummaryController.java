package com.govipos.cashier.presentation;

import com.govipos.cashier.application.service.CheckoutCalculationService;
import com.govipos.cashier.domain.model.CartItem;
import com.govipos.cashier.domain.model.CheckoutBillSummary;
import com.govipos.cashier.domain.model.SaleTransaction.TransactionMode;
import com.govipos.cashier.domain.model.Scheme;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.util.Objects;
import javafx.collections.ListChangeListener;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/**
 * JavaFX controller for the Cashier Dashboard checkout pricing summary panel.
 * Automatically recalculates line totals, government scheme discounts, credit allocations,
 * and the grand total whenever cart items, active schemes, transaction mode, or selected
 * customer change in {@link CashierSessionContext}.
 */
public class BillSummaryController {

    private static final String CREDIT_OK_CLASS = "bill-credit-ok-badge";
    private static final String CREDIT_WARN_CLASS = "bill-credit-warn-badge";

    @FXML private VBox billSummaryRoot;
    @FXML private Label itemCountPill;
    @FXML private Label approvalWarningPill;
    @FXML private HBox calculationErrorBanner;
    @FXML private Label calculationErrorLabel;
    @FXML private Label subtotalLabel;
    @FXML private Label appliedSchemesBadge;
    @FXML private Label schemeDiscountLabel;
    @FXML private HBox creditAllocationRow;
    @FXML private Label creditStatusBadge;
    @FXML private Label creditAllocationLabel;
    @FXML private Label remainingPayableLabel;
    @FXML private Label modeSummaryLabel;
    @FXML private Label grandTotalLabel;

    private CashierSessionContext sessionContext;
    private CheckoutCalculationService calculationService;

    public void init(
            CashierSessionContext sessionContext,
            CheckoutCalculationService calculationService
    ) {
        this.sessionContext = Objects.requireNonNull(sessionContext, "Session context is required");
        this.calculationService = Objects.requireNonNull(calculationService, "Calculation service is required");

        this.sessionContext.getCartItems().addListener(
                (ListChangeListener<CartItem>) change -> recalculateBill()
        );
        this.sessionContext.getActiveSchemes().addListener(
                (ListChangeListener<Scheme>) change -> recalculateBill()
        );
        this.sessionContext.transactionModeProperty().addListener(
                (obs, oldMode, newMode) -> recalculateBill()
        );
        this.sessionContext.selectedCustomerProperty().addListener(
                (obs, oldCust, newCust) -> recalculateBill()
        );

        recalculateBill();
    }

    /**
     * Recomputes the current checkout bill summary from session state and updates both
     * {@link CashierSessionContext#billSummaryProperty()} and the UI labels.
     */
    public CheckoutBillSummary recalculateBill() {
        if (sessionContext == null || calculationService == null) {
            return CheckoutBillSummary.empty(TransactionMode.CASH);
        }
        try {
            CheckoutBillSummary summary = calculationService.calculateBill(
                    sessionContext.getCartItems(),
                    sessionContext.getActiveSchemes(),
                    sessionContext.getTransactionMode(),
                    sessionContext.getSelectedCustomer()
            );
            sessionContext.setBillSummary(summary);
            hideError();
            renderSummary(summary);
            return summary;
        } catch (RuntimeException ex) {
            showError(ex.getMessage());
            CheckoutBillSummary fallback = CheckoutBillSummary.empty(sessionContext.getTransactionMode());
            sessionContext.setBillSummary(fallback);
            renderSummary(fallback);
            return fallback;
        }
    }

    private void renderSummary(CheckoutBillSummary summary) {
        if (itemCountPill != null) {
            String itemWord = summary.distinctItemCount() == 1 ? "item" : "items";
            String unitWord = summary.totalQuantity() == 1 ? "unit" : "units";
            itemCountPill.setText(summary.distinctItemCount() + " " + itemWord
                    + " • " + summary.totalQuantity() + " " + unitWord);
        }

        if (approvalWarningPill != null) {
            boolean showWarn = summary.hasPendingApprovals();
            approvalWarningPill.setVisible(showWarn);
            approvalWarningPill.setManaged(showWarn);
        }

        if (subtotalLabel != null) {
            subtotalLabel.setText("Rs. " + formatLkr(summary.subtotalBeforeDiscount()));
        }

        if (schemeDiscountLabel != null) {
            schemeDiscountLabel.setText("- Rs. " + formatLkr(summary.totalSchemeDiscount()));
        }

        if (appliedSchemesBadge != null) {
            int schemeCount = summary.appliedSchemeIds().size();
            boolean showSchemes = schemeCount > 0;
            appliedSchemesBadge.setVisible(showSchemes);
            appliedSchemesBadge.setManaged(showSchemes);
            if (showSchemes) {
                appliedSchemesBadge.setText(schemeCount == 1
                        ? "1 scheme applied"
                        : schemeCount + " schemes applied");
            }
        }

        if (creditAllocationRow != null) {
            boolean isCreditMode = summary.transactionMode() == TransactionMode.CREDIT;
            creditAllocationRow.setVisible(isCreditMode);
            creditAllocationRow.setManaged(isCreditMode);
            if (isCreditMode) {
                updateCreditRow(summary);
            }
        }

        if (modeSummaryLabel != null) {
            String modePrefix = summary.transactionMode() == TransactionMode.CREDIT
                    ? "Credit Sale"
                    : "Cash Sale";
            modeSummaryLabel.setText(modePrefix + " • After applicable government schemes");
        }

        if (grandTotalLabel != null) {
            grandTotalLabel.setText("Rs. " + formatLkr(summary.grandTotal()));
        }
    }

    private void updateCreditRow(CheckoutBillSummary summary) {
        if (creditAllocationLabel != null) {
            creditAllocationLabel.setText("Credit Covered: Rs. " + formatLkr(summary.creditAmount()));
        }
        if (remainingPayableLabel != null) {
            remainingPayableLabel.setText("Remaining Payable: Rs. " + formatLkr(summary.remainingPayable()));
        }
        if (creditStatusBadge != null) {
            creditStatusBadge.getStyleClass().removeAll(CREDIT_OK_CLASS, CREDIT_WARN_CLASS);
            if (summary.isEmpty()) {
                creditStatusBadge.setText("Credit Mode");
                creditStatusBadge.getStyleClass().add(CREDIT_OK_CLASS);
            } else if (summary.creditSufficient()) {
                creditStatusBadge.setText("Credit Sufficient");
                creditStatusBadge.getStyleClass().add(CREDIT_OK_CLASS);
            } else {
                creditStatusBadge.setText(sessionContext.getSelectedCustomer() == null
                        ? "Select Customer"
                        : "Exceeds Credit Limit");
                creditStatusBadge.getStyleClass().add(CREDIT_WARN_CLASS);
            }
        }
    }

    private void showError(String message) {
        if (calculationErrorBanner == null || calculationErrorLabel == null) {
            return;
        }
        calculationErrorLabel.setText(message != null ? message : "Unable to calculate checkout total.");
        calculationErrorBanner.setVisible(true);
        calculationErrorBanner.setManaged(true);
    }

    private void hideError() {
        if (calculationErrorBanner == null) {
            return;
        }
        calculationErrorBanner.setVisible(false);
        calculationErrorBanner.setManaged(false);
    }

    private static String formatLkr(BigDecimal amount) {
        BigDecimal safe = amount != null ? amount.setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        return new DecimalFormat("#,##0.00").format(safe);
    }
}
