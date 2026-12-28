package com.govipos.branch;

import com.govipos.cashier.infrastructure.persistence.DatabaseManager;
import com.govipos.cashier.infrastructure.persistence.HardcodedProductRepository;
import com.govipos.common.schemes.SchemeDao;
import com.govipos.common.schemes.SchemeService;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * Controller for the Branch Manager Dashboard shell hosting the Manage Schemes entry point.
 */
public class BranchManagerShellController {

    @FXML private VBox dashboardCard;
    @FXML private Button manageSchemesBtn;

    private SchemeService schemeService;

    @FXML
    private void initialize() {
        DatabaseManager dbManager = new DatabaseManager();
        this.schemeService = new SchemeService(new SchemeDao(dbManager), new HardcodedProductRepository());
    }

    public void init(SchemeService schemeService) {
        this.schemeService = schemeService;
    }

    @FXML
    private void onOpenManageSchemes() {
        Window owner = manageSchemesBtn.getScene() != null ? manageSchemesBtn.getScene().getWindow() : null;
        ManageSchemesDialog.showManageSchemesModal(owner, schemeService, null);
    }
}
