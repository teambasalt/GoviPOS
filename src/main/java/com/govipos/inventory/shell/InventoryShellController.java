package com.govipos.inventory.shell;

import com.govipos.inventory.dashboard.AddNewItemController;
import com.govipos.inventory.dashboard.InventoryBatchDao;
import com.govipos.inventory.dashboard.InventoryDashboardController;
import com.govipos.inventory.dashboard.InventoryDashboardService;
import com.govipos.inventory.db.InventoryDatabaseManager;
import com.govipos.inventory.header.InventoryHeaderController;
import com.govipos.inventory.model.InventoryAction;
import java.io.IOException;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.SVGPath;

/**
 * Root shell controller for the GoviPOS Inventory Manager Dashboard.
 */
public class InventoryShellController {

    private static final double DESIGN_WIDTH = 1366.0;
    private static final double CONTAINER_WIDTH = 1046.0;
    private static final double ADD_ITEM_CONTAINER_WIDTH = 820.0;
    private static final double DESIGN_TOP_GAP = 70.0;
    private static final double ADD_ITEM_TOP_GAP = 34.0;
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
        if (action == InventoryAction.ADD_NEW_ITEM) {
            isDashboardLoaded = false;
            if (centerScrollPane != null) {
                centerScrollPane.setFitToHeight(false);
                centerScrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
            }
            setTopBarDimensions(65.0);
            loadBackToInventoryHubHeader();
            loadAddNewItemModule();
        } else {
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

    private void loadBackToInventoryHubHeader() {
        HBox subHeader = new HBox();
        subHeader.setAlignment(Pos.CENTER_LEFT);
        subHeader.setMinHeight(65.0);
        subHeader.setPrefHeight(65.0);
        subHeader.setMaxHeight(65.0);
        subHeader.setMaxWidth(Double.MAX_VALUE);
        subHeader.getStyleClass().add("subheader-breadcrumb-bar");

        SVGPath arrowIcon = new SVGPath();
        arrowIcon.setFill(javafx.scene.paint.Color.web("#003820"));
        arrowIcon.setContent("M5.86875 10.25L10.0688 6.05L9 5L3 11L9 17L10.0688 15.95L5.86875 11.75H15V10.25H5.86875Z");

        StackPane iconWrapper = new StackPane(new Group(arrowIcon));
        iconWrapper.setMinSize(18.0, 18.0);
        iconWrapper.setPrefSize(18.0, 18.0);
        iconWrapper.setMaxSize(18.0, 18.0);
        iconWrapper.setMouseTransparent(true);

        Button backBtn = new Button("Back to Inventory Hub");
        backBtn.setGraphic(iconWrapper);
        backBtn.setGraphicTextGap(8.0);
        backBtn.getStyleClass().add("back-hub-btn");
        backBtn.setOnAction(e -> dashboardService.selectAction(sessionContext, InventoryAction.DASHBOARD));

        subHeader.getChildren().add(backBtn);
        setTopBarContent(subHeader);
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

    private void loadAddNewItemModule() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/govipos/inventory/dashboard/AddNewItemView.fxml"));
            Node view = loader.load();
            AddNewItemController controller = loader.getController();
            controller.init(sessionContext, dashboardService);
            setDashboardContent(view);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load AddNewItemView.fxml", e);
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
            InventoryAction action = sessionContext.getCurrentAction();
            boolean isAddItem = action == InventoryAction.ADD_NEW_ITEM;
            double targetWidth = isAddItem ? ADD_ITEM_CONTAINER_WIDTH : CONTAINER_WIDTH;

            double cw;
            if (isAddItem) {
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
            if (isAddItem && ch < 860.0) {
                ch = 860.0;
            }

            double free = Math.max(0, viewportHeight - ch);
            double top;
            if (isAddItem) {
                top = Math.max(ADD_ITEM_TOP_GAP, free / 2.0);
                double totalHeight = Math.max(viewportHeight, ch + top + 48.0);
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
