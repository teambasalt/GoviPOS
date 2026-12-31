package com.govipos.inventory.presentation;

import com.govipos.inventory.application.service.AddItemService;
import com.govipos.inventory.application.service.AddSupplierService;
import com.govipos.inventory.application.service.GrnService;
import com.govipos.inventory.application.service.InventoryDashboardService;
import com.govipos.inventory.application.service.ProductDetailsService;
import com.govipos.inventory.domain.model.InventoryAction;
import com.govipos.inventory.infrastructure.api.GrnApiClient;
import com.govipos.inventory.infrastructure.api.ProductApiClient;
import com.govipos.inventory.infrastructure.api.SupplierApiClient;
import java.io.IOException;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;

/**
 * Root shell controller for the GoviPOS Inventory Manager Dashboard.
 */
public class InventoryShellController {

    private static final double DESIGN_WIDTH = 1366.0;
    private static final double CONTAINER_WIDTH = 1046.0;
    private static final double SUPPLIER_CONTAINER_WIDTH = 900.0;
    private static final double GRN_CONTAINER_WIDTH = 1120.0;
    private static final double DESIGN_TOP_GAP = 70.0;
    private static final double SUPPLIER_TOP_GAP = 32.0;
    private static final double DESIGN_FREE_SPACE = 178.0;
    private static final double MIN_SIDE_MARGIN = 32.0;
    private static final double MIN_VERTICAL_MARGIN = 24.0;

    @FXML private BorderPane rootShell;
    @FXML private Pane topBar;
    @FXML private ScrollPane centerScrollPane;
    @FXML private Pane contentViewport;
    @FXML private Pane dashboardPane;

    private final InventorySessionContext sessionContext = new InventorySessionContext();
    private final InventoryDashboardService dashboardService = new InventoryDashboardService();
    private final AddItemService addItemService = new AddItemService(new ProductApiClient());
    private final AddSupplierService addSupplierService = new AddSupplierService(new SupplierApiClient());
    private final GrnService grnService = new GrnService(new GrnApiClient());
    private final ProductDetailsService productDetailsService = new ProductDetailsService();

    private boolean isDashboardLoaded = false;

    @FXML
    private void initialize() {
        sessionContext.currentActionProperty().addListener((obs, oldAction, newAction) ->
                applyCurrentActionView(newAction));
        applyCurrentActionView(sessionContext.getCurrentAction());
        configureResponsiveLayout();
    }

    private void applyCurrentActionView(InventoryAction action) {
        if (action == InventoryAction.ADD_NEW_SUPPLIER
                || action == InventoryAction.ADD_NEW_ITEM
                || action == InventoryAction.ADD_GRN
                || action == InventoryAction.ALL_PRODUCT_DETAILS) {
            isDashboardLoaded = false;
            if (centerScrollPane != null) {
                centerScrollPane.setFitToHeight(false);
                centerScrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
            }
            setTopBarDimensions(64.0);
            loadBackToInventoryHubHeader();
            if (action == InventoryAction.ADD_NEW_ITEM) {
                loadAddNewItemModule();
            } else if (action == InventoryAction.ADD_GRN) {
                loadAddGrnModule();
            } else if (action == InventoryAction.ALL_PRODUCT_DETAILS) {
                loadAllProductDetailsModule();
            } else {
                loadAddNewSupplierModule();
            }
        } else if (!isDashboardLoaded) {
            isDashboardLoaded = true;
            if (centerScrollPane != null) {
                centerScrollPane.setFitToHeight(true);
            }
            setTopBarDimensions(80.0);
            loadHeaderModule();
            loadDashboardModule();
        }
    }

    private void loadBackToInventoryHubHeader() {
        HBox subHeader = new HBox();
        subHeader.setAlignment(Pos.CENTER_LEFT);
        subHeader.setMinHeight(64.0);
        subHeader.setPrefHeight(64.0);
        subHeader.setMaxHeight(64.0);
        subHeader.setMaxWidth(Double.MAX_VALUE);
        subHeader.getStyleClass().add("supplier-subheader-bar");

        Button backBtn = new Button("←  Back to Inventory Hub");
        backBtn.getStyleClass().add("supplier-back-btn");
        backBtn.setOnAction(e -> dashboardService.selectAction(sessionContext, InventoryAction.DASHBOARD));

        subHeader.getChildren().add(backBtn);
        setTopBarContent(subHeader);
    }

    private void loadAddGrnModule() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/govipos/inventory/grn/GrnEntryView.fxml"));
            Node view = loader.load();
            GrnEntryController controller = loader.getController();
            controller.init(
                    sessionContext,
                    dashboardService,
                    grnService,
                    () -> dashboardService.selectAction(sessionContext, InventoryAction.ADD_NEW_SUPPLIER),
                    () -> dashboardService.selectAction(sessionContext, InventoryAction.ADD_NEW_ITEM)
            );
            setDashboardContent(view);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load GrnEntryView.fxml", e);
        }
    }

    private void loadAllProductDetailsModule() {
        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/com/govipos/inventory/details/AllProductDetailsView.fxml"));
            Node view = loader.load();
            AllProductDetailsController controller = loader.getController();
            controller.init(productDetailsService);
            setDashboardContent(view);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load AllProductDetailsView.fxml", e);
        }
    }

    private void loadAddNewItemModule() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/govipos/inventory/item/AddNewItemView.fxml"));
            Node view = loader.load();
            AddNewItemController controller = loader.getController();
            controller.init(addItemService);
            setDashboardContent(view);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load AddNewItemView.fxml", e);
        }
    }

    private void loadAddNewSupplierModule() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/govipos/inventory/supplier/AddNewSupplierView.fxml"));
            Node view = loader.load();
            AddNewSupplierController controller = loader.getController();
            controller.init(sessionContext, dashboardService, addSupplierService);
            setDashboardContent(view);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load AddNewSupplierView.fxml", e);
        }
    }

    private void setTopBarDimensions(double height) {
        if (topBar != null) {
            topBar.setMinHeight(height);
            topBar.setPrefHeight(height);
            topBar.setMaxHeight(height);
        }
    }

    private void loadHeaderModule() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/govipos/inventory/header/InventoryHeaderView.fxml"));
            Node view = loader.load();
            InventoryHeaderController controller = loader.getController();
            controller.init(sessionContext);
            setTopBarContent(view);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load InventoryHeaderView.fxml", e);
        }
    }

    private void loadDashboardModule() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/govipos/inventory/dashboard/InventoryDashboardView.fxml"));
            Node view = loader.load();
            InventoryDashboardController controller = loader.getController();
            controller.init(sessionContext, dashboardService);
            setDashboardContent(view);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load InventoryDashboardView.fxml", e);
        }
    }

    private void configureResponsiveLayout() {
        if (contentViewport == null || dashboardPane == null) {
            return;
        }
        Runnable relayout = () -> {
            double w = contentViewport.getWidth();
            double viewportHeight = centerScrollPane != null && centerScrollPane.getViewportBounds() != null
                    ? centerScrollPane.getViewportBounds().getHeight()
                    : contentViewport.getHeight();
            if (w <= 0 || viewportHeight <= 0) {
                return;
            }
            InventoryAction currentAction = sessionContext.getCurrentAction();
            boolean isGrnView = currentAction == InventoryAction.ADD_GRN
                    || currentAction == InventoryAction.ALL_PRODUCT_DETAILS;
            boolean isFormView = currentAction == InventoryAction.ADD_NEW_SUPPLIER
                    || currentAction == InventoryAction.ADD_NEW_ITEM
                    || isGrnView;
            double targetWidth = isGrnView
                    ? GRN_CONTAINER_WIDTH
                    : (isFormView ? SUPPLIER_CONTAINER_WIDTH : CONTAINER_WIDTH);
            double cw;
            if (isFormView) {
                cw = Math.max(0, Math.min(w - 2 * MIN_SIDE_MARGIN, targetWidth));
            } else {
                double proportional = w * targetWidth / DESIGN_WIDTH;
                double fixed = Math.min(w - 2 * MIN_SIDE_MARGIN, targetWidth);
                cw = Math.max(0, Math.max(proportional, fixed));
            }

            dashboardPane.setPrefWidth(cw);
            dashboardPane.applyCss();
            dashboardPane.autosize();
            double ch = Math.max(dashboardPane.prefHeight(cw), dashboardPane.getLayoutBounds().getHeight());

            double free = Math.max(0, viewportHeight - ch);
            double top;
            if (isFormView) {
                top = Math.max(SUPPLIER_TOP_GAP, free / 2.0);
                double totalHeight = Math.max(viewportHeight, ch + top + 36.0);
                contentViewport.setMinHeight(totalHeight);
                contentViewport.setPrefHeight(totalHeight);
            } else {
                top = Math.max(free * DESIGN_TOP_GAP / DESIGN_FREE_SPACE, Math.min(MIN_VERTICAL_MARGIN, free / 2.0));
                contentViewport.setMinHeight(-1);
                contentViewport.setPrefHeight(-1);
            }
            dashboardPane.resizeRelocate(Math.round((w - cw) / 2.0), Math.round(top), cw, ch);
        };
        contentViewport.widthProperty().addListener((obs, oldV, newV) -> relayout.run());
        contentViewport.heightProperty().addListener((obs, oldV, newV) -> relayout.run());
        if (centerScrollPane != null) {
            centerScrollPane.viewportBoundsProperty().addListener((obs, oldV, newV) -> relayout.run());
        }
        dashboardPane.layoutBoundsProperty().addListener((obs, oldV, newV) -> relayout.run());
        sessionContext.currentActionProperty().addListener((obs, oldV, newV) -> relayout.run());
    }

    public InventorySessionContext getSessionContext() {
        return sessionContext;
    }

    public void setTopBarContent(Node node) {
        topBar.getChildren().setAll(node);
    }

    public void setDashboardContent(Node node) {
        dashboardPane.getChildren().setAll(node);
    }
}
