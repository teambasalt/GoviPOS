package com.govipos.inventory.presentation;

import com.govipos.inventory.application.service.ProductDetailsService;
import com.govipos.inventory.application.service.ProductDetailsService.ExpiryStatus;
import com.govipos.inventory.domain.model.BatchPageResult;
import com.govipos.inventory.domain.model.Category;
import com.govipos.inventory.domain.model.ProductBatchDetail;
import com.govipos.inventory.domain.model.ProductDetailsSummary;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;
import javafx.util.Duration;
import javafx.util.StringConverter;

/**
 * Controller for the "All Product Details" screen.
 */
public class AllProductDetailsController {

    private record StockOption(String code, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private static final Category ALL_CATEGORIES = new Category(0, "All");
    private static final List<StockOption> STOCK_OPTIONS = List.of(
            new StockOption("all", "All"),
            new StockOption("low_stock", "Low stock"),
            new StockOption("expiring_soon", "Expiring soon"),
            new StockOption("expired", "Expired")
    );
    private static final NumberFormat INT_FMT = NumberFormat.getIntegerInstance(Locale.US);

    @FXML private VBox rootContainer;
    @FXML private Label totalBatchesLabel;
    @FXML private Label lowStockBatchesLabel;
    @FXML private Label expiredBatchesLabel;

    @FXML private TextField searchField;
    @FXML private ComboBox<Category> categoryComboBox;
    @FXML private ComboBox<StockOption> stockComboBox;
    @FXML private Label matchingCountLabel;

    @FXML private HBox errorBanner;
    @FXML private Label errorMessageLabel;
    @FXML private VBox loadingOverlay;
    @FXML private VBox emptyOverlay;
    @FXML private Label emptyStateLabel;

    @FXML private TableView<ProductBatchDetail> batchesTable;
    @FXML private TableColumn<ProductBatchDetail, String> colBatchNo;
    @FXML private TableColumn<ProductBatchDetail, String> colItemName;
    @FXML private TableColumn<ProductBatchDetail, String> colCategory;
    @FXML private TableColumn<ProductBatchDetail, ProductBatchDetail> colAvailableQty;
    @FXML private TableColumn<ProductBatchDetail, String> colMinQty;
    @FXML private TableColumn<ProductBatchDetail, ProductBatchDetail> colExpDate;
    @FXML private TableColumn<ProductBatchDetail, ProductBatchDetail> colEdit;

    @FXML private Label showingRangeLabel;
    @FXML private ComboBox<Integer> pageSizeComboBox;
    @FXML private Button prevPageBtn;
    @FXML private HBox pageButtonsBox;
    @FXML private Button nextPageBtn;

    private ProductDetailsService detailsService;
    private final PauseTransition searchDebounce = new PauseTransition(Duration.millis(300));
    private boolean initializingControls = false;
    private int currentPage = 1;
    private int totalItems = 0;

    @FXML
    private void initialize() {
        configureTableColumns();
        configureControls();
        configureCtrlKShortcut();
    }

    public void init(ProductDetailsService detailsService) {
        this.detailsService = detailsService;
        loadCategories();
        loadSummary();
        loadBatches();
    }

    private void configureTableColumns() {
        if (batchesTable != null) {
            batchesTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        }

        colBatchNo.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().batchNo()));
        colBatchNo.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    getStyleClass().remove("details-batch-no-cell");
                } else {
                    setText(item);
                    if (!getStyleClass().contains("details-batch-no-cell")) {
                        getStyleClass().add("details-batch-no-cell");
                    }
                }
            }
        });

        colItemName.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().itemName()));
        colCategory.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().category()));

        colAvailableQty.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue()));
        colAvailableQty.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(ProductBatchDetail item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    return;
                }
                Label pill = new Label(ProductDetailsService.formatQuantity(item.qtyRemaining(), item.unit()));
                pill.getStyleClass().add(item.lowStock() ? "details-qty-pill-low" : "details-qty-pill-ok");
                HBox wrapper = new HBox(pill);
                wrapper.setAlignment(Pos.CENTER_LEFT);
                setGraphic(wrapper);
            }
        });

        colMinQty.setCellValueFactory(c -> new SimpleStringProperty(
                ProductDetailsService.formatQuantity(c.getValue().minQuantity(), c.getValue().unit())));

        colExpDate.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue()));
        colExpDate.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(ProductBatchDetail item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    return;
                }
                LocalDate today = LocalDate.now(ProductDetailsService.STORE_ZONE);
                ExpiryStatus status = ProductDetailsService.evaluateExpiryStatus(item.expiryDate(), today);
                String formatted = ProductDetailsService.formatDisplayDate(item.expiryDate());

                HBox box = new HBox(6.0);
                box.setAlignment(Pos.CENTER_LEFT);
                Label dateLbl = new Label(formatted);

                if (status == ExpiryStatus.EXPIRED) {
                    dateLbl.getStyleClass().add("details-exp-expired");
                    Label tag = new Label("Expired");
                    tag.getStyleClass().add("details-exp-expired");
                    box.getChildren().addAll(dateLbl, tag);
                } else if (status == ExpiryStatus.SOON) {
                    dateLbl.getStyleClass().add("details-exp-soon");
                    Label tag = new Label("Soon");
                    tag.getStyleClass().add("details-exp-soon");
                    box.getChildren().addAll(dateLbl, tag);
                } else {
                    dateLbl.getStyleClass().add("details-exp-normal");
                    box.getChildren().add(dateLbl);
                }
                setGraphic(box);
            }
        });

        colEdit.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue()));
        colEdit.setCellFactory(col -> new TableCell<>() {
            private final Button editBtn = createEditIconButton();

            {
                editBtn.setOnAction(e -> {
                    ProductBatchDetail row = getItem();
                    if (row != null) {
                        onEditBatch(row);
                    }
                });
            }

            @Override
            protected void updateItem(ProductBatchDetail item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                } else {
                    HBox box = new HBox(editBtn);
                    box.setAlignment(Pos.CENTER);
                    setGraphic(box);
                }
            }
        });
    }

    private static Button createEditIconButton() {
        SVGPath icon = new SVGPath();
        icon.setContent("M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a1.003 1.003 0 0 0 0-1.42l-2.34-2.34a1.003 1.003 0 0 0-1.42 0l-1.83 1.83 3.75 3.75 1.84-1.82z");
        icon.setStyle("-fx-fill: #006C49;");
        StackPane iconPane = new StackPane(new Group(icon));
        iconPane.setMinSize(16, 16);
        iconPane.setPrefSize(16, 16);
        iconPane.setMaxSize(16, 16);

        Button btn = new Button();
        btn.setGraphic(iconPane);
        btn.getStyleClass().add("details-edit-icon-btn");
        return btn;
    }

    private void configureControls() {
        initializingControls = true;

        categoryComboBox.getItems().setAll(ALL_CATEGORIES);
        categoryComboBox.setValue(ALL_CATEGORIES);
        categoryComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(Category cat) {
                return cat == null ? "All" : cat.name();
            }

            @Override
            public Category fromString(String s) {
                return ALL_CATEGORIES;
            }
        });
        categoryComboBox.valueProperty().addListener((obs, oldV, newV) -> {
            if (!initializingControls) {
                currentPage = 1;
                loadBatches();
            }
        });

        stockComboBox.getItems().setAll(STOCK_OPTIONS);
        stockComboBox.setValue(STOCK_OPTIONS.get(0));
        stockComboBox.valueProperty().addListener((obs, oldV, newV) -> {
            if (!initializingControls) {
                currentPage = 1;
                loadBatches();
            }
        });

        pageSizeComboBox.getItems().setAll(ProductDetailsService.PAGE_SIZE_OPTIONS);
        pageSizeComboBox.setValue(ProductDetailsService.DEFAULT_PAGE_SIZE);
        pageSizeComboBox.valueProperty().addListener((obs, oldV, newV) -> {
            if (!initializingControls && newV != null) {
                currentPage = 1;
                loadBatches();
            }
        });

        searchDebounce.setOnFinished(e -> {
            currentPage = 1;
            loadBatches();
        });
        searchField.textProperty().addListener((obs, oldV, newV) -> searchDebounce.playFromStart());

        initializingControls = false;
    }

    private void configureCtrlKShortcut() {
        if (rootContainer == null) {
            return;
        }
        rootContainer.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                newScene.getAccelerators().put(
                        new KeyCodeCombination(KeyCode.K, KeyCombination.CONTROL_DOWN),
                        () -> {
                            if (searchField != null) {
                                searchField.requestFocus();
                            }
                        }
                );
            }
        });
    }

    private void loadCategories() {
        if (detailsService == null) {
            return;
        }
        detailsService.loadCategories().whenComplete((cats, err) -> Platform.runLater(() -> {
            if (err == null && cats != null) {
                initializingControls = true;
                categoryComboBox.getItems().setAll(ALL_CATEGORIES);
                categoryComboBox.getItems().addAll(cats);
                categoryComboBox.setValue(ALL_CATEGORIES);
                initializingControls = false;
            }
        }));
    }

    private void loadSummary() {
        if (detailsService == null) {
            return;
        }
        detailsService.loadSummary().whenComplete((summary, err) -> Platform.runLater(() -> {
            if (err != null || summary == null) {
                totalBatchesLabel.setText("0");
                lowStockBatchesLabel.setText("0 batches");
                expiredBatchesLabel.setText("0 batches");
                return;
            }
            applySummary(summary);
        }));
    }

    private void applySummary(ProductDetailsSummary summary) {
        totalBatchesLabel.setText(INT_FMT.format(summary.totalBatches()));
        lowStockBatchesLabel.setText(formatBatchCount(summary.lowStockBatches()));
        expiredBatchesLabel.setText(formatBatchCount(summary.expiredBatches()));
    }

    private void loadBatches() {
        if (detailsService == null) {
            return;
        }
        hideError();
        setLoading(true);

        String search = searchField.getText() == null ? "" : searchField.getText().trim();
        Category selectedCat = categoryComboBox.getValue();
        Integer categoryId = (selectedCat != null && selectedCat.id() > 0) ? selectedCat.id() : null;
        StockOption selectedStock = stockComboBox.getValue();
        String stockCode = selectedStock != null ? selectedStock.code() : "all";
        int pageSize = pageSizeComboBox.getValue() != null
                ? pageSizeComboBox.getValue()
                : ProductDetailsService.DEFAULT_PAGE_SIZE;

        detailsService.loadBatches(search, categoryId, stockCode, currentPage, pageSize)
                .whenComplete((result, err) -> Platform.runLater(() -> {
                    setLoading(false);
                    if (err != null) {
                        batchesTable.getItems().clear();
                        totalItems = 0;
                        updatePaginationUi(0, pageSize);
                        showError(extractMessage(err));
                        return;
                    }
                    applyPageResult(result);
                }));
    }

    private void applyPageResult(BatchPageResult result) {
        List<ProductBatchDetail> items = result != null && result.items() != null ? result.items() : List.of();
        totalItems = result != null ? result.total() : 0;
        int pageSize = result != null && result.pageSize() > 0
                ? result.pageSize()
                : ProductDetailsService.DEFAULT_PAGE_SIZE;

        batchesTable.getItems().setAll(items);
        matchingCountLabel.setText(formatBatchCount(totalItems));

        boolean isEmpty = items.isEmpty();
        emptyOverlay.setVisible(isEmpty);
        emptyOverlay.setManaged(isEmpty);
        updatePaginationUi(totalItems, pageSize);
    }

    private void updatePaginationUi(int total, int pageSize) {
        int totalPages = Math.max(1, (int) Math.ceil((double) total / pageSize));
        if (currentPage > totalPages) {
            currentPage = totalPages;
        }

        if (total == 0) {
            showingRangeLabel.setText("Showing 0 of 0 batches");
        } else {
            int start = (currentPage - 1) * pageSize + 1;
            int end = Math.min(currentPage * pageSize, total);
            showingRangeLabel.setText("Showing " + start + "–" + end + " of " + INT_FMT.format(total) + " batches");
        }

        prevPageBtn.setDisable(currentPage <= 1);
        nextPageBtn.setDisable(currentPage >= totalPages || total == 0);

        pageButtonsBox.getChildren().clear();
        if (total == 0) {
            return;
        }

        int startPage = Math.max(1, currentPage - 1);
        int endPage = Math.min(totalPages, currentPage + 1);
        if (startPage > 1) {
            addPageButton(1);
            if (startPage > 2) {
                pageButtonsBox.getChildren().add(new Label("…"));
            }
        }
        for (int p = startPage; p <= endPage; p++) {
            addPageButton(p);
        }
        if (endPage < totalPages) {
            if (endPage < totalPages - 1) {
                pageButtonsBox.getChildren().add(new Label("…"));
            }
            addPageButton(totalPages);
        }
    }

    private void addPageButton(int pageNum) {
        Button btn = new Button(String.valueOf(pageNum));
        btn.getStyleClass().add(pageNum == currentPage ? "details-page-btn-active" : "details-page-btn");
        btn.setOnAction(e -> {
            if (currentPage != pageNum) {
                currentPage = pageNum;
                loadBatches();
            }
        });
        pageButtonsBox.getChildren().add(btn);
    }

    private void onEditBatch(ProductBatchDetail batch) {
        EditBatchDialog.showAndWait(rootContainer.getScene() != null ? rootContainer.getScene().getWindow() : null, batch)
                .ifPresent(req -> {
                    setLoading(true);
                    detailsService.updateBatch(batch.id(), req).whenComplete((v, err) -> Platform.runLater(() -> {
                        setLoading(false);
                        if (err != null) {
                            showError(extractMessage(err));
                            return;
                        }
                        loadSummary();
                        loadBatches();
                    }));
                });
    }

    @FXML
    private void onPrevPage() {
        if (currentPage > 1) {
            currentPage--;
            loadBatches();
        }
    }

    @FXML
    private void onNextPage() {
        int pageSize = pageSizeComboBox.getValue() != null
                ? pageSizeComboBox.getValue()
                : ProductDetailsService.DEFAULT_PAGE_SIZE;
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / pageSize));
        if (currentPage < totalPages) {
            currentPage++;
            loadBatches();
        }
    }

    @FXML
    private void onRetry() {
        loadCategories();
        loadSummary();
        loadBatches();
    }

    private void setLoading(boolean loading) {
        loadingOverlay.setVisible(loading);
        loadingOverlay.setManaged(loading);
        if (loading) {
            emptyOverlay.setVisible(false);
            emptyOverlay.setManaged(false);
        }
    }

    private void showError(String message) {
        errorMessageLabel.setText(message);
        errorBanner.setVisible(true);
        errorBanner.setManaged(true);
    }

    private void hideError() {
        errorBanner.setVisible(false);
        errorBanner.setManaged(false);
    }

    private static String formatBatchCount(int count) {
        return INT_FMT.format(count) + (count == 1 ? " batch" : " batches");
    }

    private static String extractMessage(Throwable err) {
        Throwable cur = err;
        while (cur.getCause() != null) {
            cur = cur.getCause();
        }
        return cur.getMessage() != null && !cur.getMessage().isBlank()
                ? cur.getMessage()
                : "Failed to load data from server.";
    }
}
