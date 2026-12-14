package com.govipos.inventory.presentation;

import com.govipos.inventory.application.service.InventoryDashboardService;
import com.govipos.inventory.domain.model.InventoryAction;
import com.govipos.inventory.infrastructure.persistence.InventoryBatchDao;
import com.govipos.inventory.infrastructure.persistence.InventoryDatabaseManager;
import java.io.IOException;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;

/**
 * Root shell controller for the GoviPOS Inventory Manager Dashboard.
 */
public class InventoryShellController {

    private static final double DESIGN_WIDTH = 1366.0;
    private static final double CONTAINER_WIDTH = 1046.0;
    private static final double DESIGN_TOP_GAP = 70.0;
    private static final double DESIGN_FREE_SPACE = 178.0;
    private static final double MIN_SIDE_MARGIN = 32.0;
    private static final double MIN_VERTICAL_MARGIN = 24.0;

    @FXML private BorderPane rootShell;
    @FXML private Pane topBar;
    @FXML private ScrollPane centerScrollPane;
    @FXML private Pane contentViewport;
    @FXML private Pane dashboardPane;

    private final InventorySessionContext sessionContext = new InventorySessionContext();
    private final InventoryDashboardService dashboardService = new InventoryDashboardService(
            new InventoryBatchDao(new InventoryDatabaseManager()));

    private boolean isDashboardLoaded = false;

    @FXML
    private void initialize() {
        sessionContext.currentActionProperty().addListener((obs, oldAction, newAction) ->
                applyCurrentActionView(newAction));
        applyCurrentActionView(sessionContext.getCurrentAction());
        configureResponsiveLayout();
    }

    private void applyCurrentActionView(InventoryAction action) {
        if (!isDashboardLoaded) {
            isDashboardLoaded = true;
            if (centerScrollPane != null) {
                centerScrollPane.setFitToHeight(true);
            }
            setTopBarDimensions(80.0);
            loadHeaderModule();
            loadDashboardModule();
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
            double proportional = w * CONTAINER_WIDTH / DESIGN_WIDTH;
            double fixed = Math.min(w - 2 * MIN_SIDE_MARGIN, CONTAINER_WIDTH);
            double cw = Math.max(0, Math.max(proportional, fixed));

            dashboardPane.setPrefWidth(cw);
            dashboardPane.applyCss();
            dashboardPane.autosize();
            double ch = Math.max(dashboardPane.prefHeight(cw), dashboardPane.getLayoutBounds().getHeight());

            double free = Math.max(0, viewportHeight - ch);
            double top = Math.max(free * DESIGN_TOP_GAP / DESIGN_FREE_SPACE, Math.min(MIN_VERTICAL_MARGIN, free / 2.0));
            contentViewport.setMinHeight(-1);
            contentViewport.setPrefHeight(-1);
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
