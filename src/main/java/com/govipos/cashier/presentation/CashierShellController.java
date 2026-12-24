package com.govipos.cashier.presentation;

import com.govipos.cashier.application.service.CheckoutCalculationService;
import com.govipos.cashier.application.service.TransactionModeService;
import com.govipos.cashier.infrastructure.persistence.CustomerCreditDao;
import com.govipos.cashier.infrastructure.persistence.DatabaseManager;
import com.govipos.cashier.infrastructure.persistence.ProductDao;
import com.govipos.common.schemes.SchemeDao;
import com.govipos.common.schemes.SchemeService;
import java.io.IOException;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;

/**
 * Root shell controller holding placeholder slots for modular sub-branch views.
 */
public class CashierShellController {

    @FXML private BorderPane rootShell;
    @FXML private Pane topBar;
    @FXML private Pane txModePane;
    @FXML private Pane customerCreditPane;
    @FXML private Pane schemesPane;
    @FXML private Pane checkoutPane;
    @FXML private Pane paymentPane;

    private final CashierSessionContext sessionContext = new CashierSessionContext();
    private final DatabaseManager dbManager = new DatabaseManager();
    private final SchemeService schemeService = new SchemeService(new SchemeDao(dbManager));
    private final CheckoutCalculationService checkoutCalculationService =
            new CheckoutCalculationService(schemeService, new ProductDao(dbManager));

    @FXML
    private void initialize() {
        loadTxModeModule();
        loadSchemesModule();
        loadBillSummaryModule();
    }

    private void loadTxModeModule() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/govipos/cashier/txmode/TxModeView.fxml"));
            Node view = loader.load();
            TxModeController controller = loader.getController();
            TransactionModeService service = new TransactionModeService(new CustomerCreditDao(dbManager));
            controller.init(sessionContext, service);
            setTxModeContent(view);
            if (customerCreditPane != null) {
                customerCreditPane.getChildren().setAll(controller.getCustomerCreditRow());
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load TxModeView.fxml", e);
        }
    }

    private void loadSchemesModule() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/govipos/cashier/schemes/SchemesView.fxml"));
            Node view = loader.load();
            SchemesController controller = loader.getController();
            controller.init(sessionContext, schemeService);
            setSchemesContent(view);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load SchemesView.fxml", e);
        }
    }

    private void loadBillSummaryModule() {
        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/com/govipos/cashier/billing/BillSummaryView.fxml")
            );
            Node view = loader.load();
            BillSummaryController controller = loader.getController();
            controller.init(sessionContext, checkoutCalculationService);
            setPaymentContent(view);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load BillSummaryView.fxml", e);
        }
    }

    public CheckoutCalculationService getCheckoutCalculationService() {
        return checkoutCalculationService;
    }

    public CashierSessionContext getSessionContext() {
        return sessionContext;
    }

    public void setTopBarContent(Node node) {
        topBar.getChildren().setAll(node);
    }

    public void setTxModeContent(Node node) {
        txModePane.getChildren().setAll(node);
    }

    public void setCustomerCreditContent(Node node) {
        if (customerCreditPane != null) {
            customerCreditPane.getChildren().setAll(node);
        }
    }

    public void setSchemesContent(Node node) {
        schemesPane.getChildren().setAll(node);
    }

    public void setCheckoutContent(Node node) {
        checkoutPane.getChildren().setAll(node);
    }

    public void setPaymentContent(Node node) {
        paymentPane.getChildren().setAll(node);
    }
}
