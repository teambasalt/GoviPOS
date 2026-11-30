package com.govipos.inventory.dashboard;

import com.govipos.inventory.model.InventoryAction;
import com.govipos.inventory.model.InventoryItem;
import com.govipos.inventory.shell.InventoryApp;
import com.govipos.inventory.shell.InventorySessionContext;
import java.math.BigDecimal;
import java.util.List;
import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;
import javafx.util.Duration;

/**
 * JavaFX Controller for the "Register New Inventory Item" (Add New Item) screen
 * (Figma Node 631:2323).
 */
public class AddNewItemController {

    public static void main(String[] args) {
        InventoryApp.main(new String[]{"--add-item"});
    }

    public static final String CAT_FERTILIZER = "Fertilizer & Soil Nutrients";
    public static final String CAT_CROP_PROTECTION = "Crop Protection / Agrochemicals";
    public static final String CAT_SEEDS = "Certified Seeds & Grains";
    public static final String CAT_ORGANIC = "Organic Amendments";

    @FXML private VBox addNewItemRoot;
    @FXML private VBox coreFormCard;
    @FXML private Label statusBadgeLabel;

    @FXML private TextField itemNameField;
    @FXML private TextField skuField;

    @FXML private Button catFertilizerBtn;
    @FXML private SVGPath catFertilizerIcon;
    @FXML private Button catCropBtn;
    @FXML private SVGPath catCropIcon;
    @FXML private Button catSeedsBtn;
    @FXML private SVGPath catSeedsIcon;
    @FXML private Button catOrganicBtn;
    @FXML private SVGPath catOrganicIcon;

    @FXML private TextField maxQuantityField;
    @FXML private TextField minQuantityField;
    @FXML private TextField currentGrnQuantityField;

    @FXML private TextField unitCostField;
    @FXML private TextField unitSalePriceField;

    @FXML private Button cancelReturnBtn;
    @FXML private Button addItemBtn;

    private InventorySessionContext sessionContext;
    private InventoryDashboardService dashboardService;
    private String selectedCategory = CAT_FERTILIZER;

    @FXML
    private void initialize() {
        if (addNewItemRoot != null) {
            addNewItemRoot.setAlignment(Pos.CENTER);
        }
        applyCategorySelection(CAT_FERTILIZER);
        playEntranceAnimation(addNewItemRoot);
    }

    public void init(InventorySessionContext sessionContext, InventoryDashboardService dashboardService) {
        this.sessionContext = sessionContext;
        this.dashboardService = dashboardService;
    }

    public String getSelectedCategory() {
        return selectedCategory;
    }

    @FXML
    private void onSelectFertilizerCategory() {
        applyCategorySelection(CAT_FERTILIZER);
    }

    @FXML
    private void onSelectCropCategory() {
        applyCategorySelection(CAT_CROP_PROTECTION);
    }

    @FXML
    private void onSelectSeedsCategory() {
        applyCategorySelection(CAT_SEEDS);
    }

    @FXML
    private void onSelectOrganicCategory() {
        applyCategorySelection(CAT_ORGANIC);
    }

    private void applyCategorySelection(String category) {
        this.selectedCategory = category;
        updatePillStyle(catFertilizerBtn, catFertilizerIcon, CAT_FERTILIZER.equals(category));
        updatePillStyle(catCropBtn, catCropIcon, CAT_CROP_PROTECTION.equals(category));
        updatePillStyle(catSeedsBtn, catSeedsIcon, CAT_SEEDS.equals(category));
        updatePillStyle(catOrganicBtn, catOrganicIcon, CAT_ORGANIC.equals(category));
    }

    private static void updatePillStyle(Button pillBtn, SVGPath iconPath, boolean active) {
        if (pillBtn == null) {
            return;
        }
        List<String> styles = pillBtn.getStyleClass();
        styles.remove("category-pill-active");
        if (active) {
            styles.add("category-pill-active");
        }
        if (iconPath != null) {
            iconPath.setFill(Color.web(active ? "#6FFBBE" : "#006C49"));
        }
    }

    @FXML
    private void onCancelAndReturnToGrn() {
        if (dashboardService != null && sessionContext != null) {
            dashboardService.selectAction(sessionContext, InventoryAction.DASHBOARD);
        }
    }

    @FXML
    private void onAddItem() {
        if (dashboardService == null || sessionContext == null) {
            return;
        }
        try {
            String itemName = itemNameField != null ? itemNameField.getText().trim() : "";
            String sku = skuField != null ? skuField.getText().trim() : "";
            int maxQty = parsePositiveInt(maxQuantityField, "Maximum Quantity");
            int minQty = parsePositiveInt(minQuantityField, "Minimum Quantity");
            int currentQty = parsePositiveInt(currentGrnQuantityField, "Current GRN Quantity");
            BigDecimal unitCost = parseDecimal(unitCostField, "Unit Cost");
            BigDecimal unitSalePrice = parseDecimal(unitSalePriceField, "Unit Sale Price");

            if (addItemBtn != null) {
                addItemBtn.setDisable(true);
            }
            showStatusBadge("Syncing item to cloud database...", false);

            dashboardService.registerNewItem(
                    sessionContext,
                    itemName,
                    sku,
                    selectedCategory,
                    maxQty,
                    minQty,
                    currentQty,
                    unitCost,
                    unitSalePrice
            ).whenComplete((savedItem, error) -> Platform.runLater(() -> {
                if (addItemBtn != null) {
                    addItemBtn.setDisable(false);
                }
                if (error != null) {
                    showStatusBadge("Error: " + error.getMessage(), true);
                } else if (savedItem != null) {
                    String syncLabel = savedItem.syncStatus() == InventoryItem.SyncStatus.SYNCED
                            ? "Saved to Cloud DB (" + savedItem.sku() + ")"
                            : "Saved Locally & Queued for Cloud (" + savedItem.sku() + ")";
                    showStatusBadge(syncLabel, false);
                }
            }));
        } catch (IllegalArgumentException e) {
            showStatusBadge(e.getMessage(), true);
        } catch (Exception e) {
            showStatusBadge("Failed to save item: " + e.getMessage(), true);
        }
    }

    private static int parsePositiveInt(TextField field, String label) {
        String raw = field != null && field.getText() != null ? field.getText().trim() : "";
        if (raw.isEmpty()) {
            throw new IllegalArgumentException(label + " is required.");
        }
        try {
            int val = Integer.parseInt(raw.replace(",", ""));
            if (val < 0) {
                throw new IllegalArgumentException(label + " cannot be negative.");
            }
            return val;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + " must be a whole number.");
        }
    }

    private static BigDecimal parseDecimal(TextField field, String label) {
        String raw = field != null && field.getText() != null ? field.getText().trim() : "";
        if (raw.isEmpty()) {
            throw new IllegalArgumentException(label + " is required.");
        }
        try {
            BigDecimal val = new BigDecimal(raw.replace(",", ""));
            if (val.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException(label + " cannot be negative.");
            }
            return val;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + " must be a valid decimal amount.");
        }
    }

    private void showStatusBadge(String message, boolean isError) {
        if (statusBadgeLabel == null) {
            return;
        }
        statusBadgeLabel.setText(message);
        statusBadgeLabel.getStyleClass().removeAll("add-item-status-error", "add-item-status-ok");
        statusBadgeLabel.getStyleClass().add(isError ? "add-item-status-error" : "add-item-status-ok");
        statusBadgeLabel.setVisible(true);
        statusBadgeLabel.setManaged(true);
    }

    private static void playEntranceAnimation(Node node) {
        if (node == null) {
            return;
        }
        node.setOpacity(0.0);
        node.setTranslateY(14.0);
        FadeTransition fade = new FadeTransition(Duration.millis(380), node);
        fade.setToValue(1.0);
        TranslateTransition slide = new TranslateTransition(Duration.millis(380), node);
        slide.setToY(0.0);
        new ParallelTransition(fade, slide).play();
    }
}
