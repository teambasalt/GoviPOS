package com.govipos.branch;

import com.govipos.cashier.domain.model.Product;
import com.govipos.cashier.domain.model.Scheme;
import com.govipos.cashier.domain.model.Scheme.SchemeType;
import com.govipos.common.schemes.SchemeDao.SchemeProductTarget;
import com.govipos.common.schemes.SchemeService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DateCell;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.util.StringConverter;

/**
 * Frameless popups for Branch Manager Schemes management:
 * 1) Manage Schemes popup - Active scheme count, search, selectable scheme cards,
 *    autofilled Edit Scheme Details form (with product search + horizontal category chips),
 *    Save Changes, Delete, Back, and "+ Add New Scheme".
 * 2) Add New Scheme popup - Creates a new Controlled Price or Controlled Quantity scheme
 *    targeted to specific product(s) (or an entire category fallback) with calendar-only DatePicker.
 */
public final class ManageSchemesDialog {

    private static final DateTimeFormatter DURATION_FORMATTER =
            DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);

    private static final List<DateTimeFormatter> FALLBACK_DATE_FORMATTERS = List.of(
            DURATION_FORMATTER,
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH),
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("M/d/yyyy", Locale.ENGLISH)
    );

    private static final String INPUT_STYLE =
            "-fx-background-color: #f3f4f6; -fx-border-color: #e5e7eb; -fx-border-radius: 8; "
            + "-fx-background-radius: 8; -fx-padding: 8 12; -fx-font-size: 12px; -fx-text-fill: #111827;";

    private static final String DATE_PICKER_STYLE =
            "-fx-background-color: #f3f4f6; -fx-border-color: #e5e7eb; -fx-border-radius: 8; "
            + "-fx-background-radius: 8; -fx-font-size: 12px; -fx-cursor: hand;";

    private static final String LABEL_STYLE =
            "-fx-text-fill: #374151; -fx-font-size: 10px; -fx-font-weight: bold;";

    private static final String CHIP_ACTIVE_STYLE =
            "-fx-background-color: #065f46; -fx-text-fill: #ffffff; -fx-font-size: 10px; "
            + "-fx-font-weight: bold; -fx-background-radius: 14; -fx-padding: 4 11; -fx-cursor: hand;";

    private static final String CHIP_INACTIVE_STYLE =
            "-fx-background-color: #f3f4f6; -fx-text-fill: #374151; -fx-border-color: #e5e7eb; "
            + "-fx-border-radius: 14; -fx-font-size: 10px; -fx-font-weight: bold; "
            + "-fx-background-radius: 14; -fx-padding: 4 11; -fx-cursor: hand;";

    private ManageSchemesDialog() {}

    public static void showManageSchemesModal(
            Window owner,
            SchemeService schemeService,
            Runnable onSchemesChanged
    ) {
        Stage dialog = createFramelessStage(owner);

        VBox root = new VBox(0);
        root.setPrefSize(920, 650);
        root.setStyle("-fx-background-color: #ffffff; -fx-background-radius: 16; "
                + "-fx-border-color: #d1d5db; -fx-border-width: 1.2; -fx-border-radius: 16; "
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.28), 24, 0, 0, 8);");

        // Top Header Bar
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(18, 24, 14, 24));
        header.setStyle("-fx-border-color: #f3f4f6; -fx-border-width: 0 0 1 0;");

        VBox titleBox = new VBox(2);
        Label titleLbl = new Label("Manage Schemes");
        titleLbl.setStyle("-fx-text-fill: #022c22; -fx-font-size: 20px; -fx-font-weight: bold;");
        Label subtitleLbl = new Label("View, add, edit, or delete active product-level & category schemes");
        subtitleLbl.setStyle("-fx-text-fill: #6b7280; -fx-font-size: 11px;");
        titleBox.getChildren().addAll(titleLbl, subtitleLbl);
        HBox.setHgrow(titleBox, Priority.ALWAYS);

        Button addNewSchemeBtn = new Button("⊕  Add New Scheme");
        addNewSchemeBtn.setStyle("-fx-background-color: #052e24; -fx-text-fill: #ffffff; -fx-font-size: 12px; "
                + "-fx-font-weight: bold; -fx-background-radius: 18; -fx-padding: 8 16; -fx-cursor: hand;");

        Button closeXBtn = new Button("✕");
        closeXBtn.setPrefSize(32, 32);
        closeXBtn.setStyle("-fx-background-color: #f3f4f6; -fx-text-fill: #374151; -fx-font-size: 13px; "
                + "-fx-font-weight: bold; -fx-background-radius: 16; -fx-cursor: hand;");
        closeXBtn.setOnAction(e -> dialog.close());

        header.getChildren().addAll(titleBox, addNewSchemeBtn, closeXBtn);

        // Split Body: Left (Active Schemes + Search + Cards) | Right (Edit Scheme Details)
        HBox body = new HBox(0);
        VBox.setVgrow(body, Priority.ALWAYS);

        // --- LEFT COLUMN ---
        VBox leftPane = new VBox(12);
        leftPane.setPrefWidth(390);
        leftPane.setPadding(new Insets(16, 18, 16, 24));
        leftPane.setStyle("-fx-background-color: #fafafa; -fx-border-color: #f3f4f6; -fx-border-width: 0 1 0 0; "
                + "-fx-background-radius: 0 0 0 16;");

        HBox searchRow = new HBox(8);
        searchRow.setAlignment(Pos.CENTER_LEFT);
        Label activeTitle = new Label("Active Schemes");
        activeTitle.setStyle("-fx-text-fill: #111827; -fx-font-size: 13px; -fx-font-weight: bold;");

        Label activeCountPill = new Label("0");
        activeCountPill.setStyle("-fx-background-color: #d1fae5; -fx-text-fill: #065f46; -fx-font-size: 11px; "
                + "-fx-font-weight: bold; -fx-background-radius: 10; -fx-padding: 2 8;");

        Region searchSpacer = new Region();
        HBox.setHgrow(searchSpacer, Priority.ALWAYS);

        TextField searchField = new TextField();
        searchField.setPromptText("🔍 Search schemes...");
        searchField.setPrefWidth(180);
        searchField.setStyle("-fx-background-color: #ffffff; -fx-border-color: #e5e7eb; -fx-border-radius: 16; "
                + "-fx-background-radius: 16; -fx-padding: 6 12; -fx-font-size: 11px;");

        searchRow.getChildren().addAll(activeTitle, activeCountPill, searchSpacer, searchField);

        VBox cardsListContainer = new VBox(10);
        cardsListContainer.setFillWidth(true);

        ScrollPane cardsScroll = new ScrollPane(cardsListContainer);
        cardsScroll.setFitToWidth(true);
        cardsScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        cardsScroll.setStyle("-fx-background: transparent; -fx-background-color: transparent; -fx-border-color: transparent;");
        VBox.setVgrow(cardsScroll, Priority.ALWAYS);

        leftPane.getChildren().addAll(searchRow, cardsScroll);

        // --- RIGHT COLUMN (Edit Scheme Details) ---
        VBox rightPane = new VBox(12);
        rightPane.setPadding(new Insets(16, 24, 16, 24));
        HBox.setHgrow(rightPane, Priority.ALWAYS);

        Label editHeader = new Label("Edit Scheme Details");
        editHeader.setStyle("-fx-text-fill: #022c22; -fx-font-size: 15px; -fx-font-weight: bold;");

        // Scheme Name
        VBox nameGroup = new VBox(4);
        Label nameLbl = new Label("SCHEME NAME");
        nameLbl.setStyle(LABEL_STYLE);
        TextField editNameField = new TextField();
        editNameField.setPromptText("e.g. Govt. Urea 50kg Controlled Scheme");
        editNameField.setStyle(INPUT_STYLE);
        nameGroup.getChildren().addAll(nameLbl, editNameField);

        // Row: Scheme Type + Value + Duration
        GridPane typeValueDurationGrid = createThreeColumnGrid();
        VBox typeGroup = new VBox(4);
        Label typeLbl = new Label("SCHEME TYPE");
        typeLbl.setStyle(LABEL_STYLE);
        ComboBox<String> editTypeCombo = new ComboBox<>(FXCollections.observableArrayList(
                SchemeType.CONTROLLED_PRICE.displayName(),
                SchemeType.CONTROLLED_QUANTITY.displayName()
        ));
        editTypeCombo.setMaxWidth(Double.MAX_VALUE);
        editTypeCombo.setValue(SchemeType.CONTROLLED_PRICE.displayName());
        editTypeCombo.setStyle(INPUT_STYLE);
        typeGroup.getChildren().addAll(typeLbl, editTypeCombo);

        VBox valueGroup = new VBox(4);
        Label editValueLbl = new Label("VALUE (RETAIL PRICE - LKR)");
        editValueLbl.setStyle(LABEL_STYLE);
        TextField editValueField = new TextField();
        editValueField.setPromptText("e.g. 1450.00");
        editValueField.setStyle(INPUT_STYLE);
        valueGroup.getChildren().addAll(editValueLbl, editValueField);

        bindDynamicValuePrompt(editTypeCombo, editValueLbl, editValueField);

        VBox durationGroup = new VBox(4);
        Label durationLbl = new Label("VALID UNTIL");
        durationLbl.setStyle(LABEL_STYLE);
        DatePicker editDurationPicker = createCalendarOnlyDatePicker();
        durationGroup.getChildren().addAll(durationLbl, editDurationPicker);

        typeValueDurationGrid.add(typeGroup, 0, 0);
        typeValueDurationGrid.add(valueGroup, 1, 0);
        typeValueDurationGrid.add(durationGroup, 2, 0);

        // Product Search & Category Chip Picker (replaces category-only dropdown)
        ProductTargetingPicker editPicker = new ProductTargetingPicker(schemeService, 155);
        VBox.setVgrow(editPicker.container, Priority.ALWAYS);

        // Status Feedback Label
        Label feedbackLbl = new Label();
        feedbackLbl.setWrapText(true);
        feedbackLbl.setVisible(false);
        feedbackLbl.setManaged(false);

        // Bottom Buttons: Delete (left) | Back + Save Changes (right)
        HBox actionRow = new HBox(10);
        actionRow.setAlignment(Pos.CENTER_LEFT);

        Button deleteBtn = new Button("🗑  Delete");
        deleteBtn.setStyle("-fx-background-color: #fee2e2; -fx-text-fill: #dc2626; -fx-font-size: 12px; "
                + "-fx-font-weight: bold; -fx-background-radius: 8; -fx-padding: 9 16; -fx-cursor: hand;");

        Region btnSpacer = new Region();
        HBox.setHgrow(btnSpacer, Priority.ALWAYS);

        Button backBtn = new Button("Back");
        backBtn.setStyle("-fx-background-color: #e5e7eb; -fx-text-fill: #1f2937; -fx-font-size: 12px; "
                + "-fx-font-weight: bold; -fx-background-radius: 8; -fx-padding: 9 18; -fx-cursor: hand;");
        backBtn.setOnAction(e -> dialog.close());

        Button saveChangesBtn = new Button("💾  Save Changes");
        saveChangesBtn.setStyle("-fx-background-color: #052e24; -fx-text-fill: #ffffff; -fx-font-size: 12px; "
                + "-fx-font-weight: bold; -fx-background-radius: 8; -fx-padding: 9 18; -fx-cursor: hand;");

        actionRow.getChildren().addAll(deleteBtn, btnSpacer, backBtn, saveChangesBtn);
        rightPane.getChildren().addAll(
                editHeader, nameGroup, typeValueDurationGrid, editPicker.container, feedbackLbl, actionRow
        );

        body.getChildren().addAll(leftPane, rightPane);
        root.getChildren().addAll(header, body);

        // Selection State Holder
        final Scheme[] selectedScheme = new Scheme[1];

        Runnable clearEditForm = () -> {
            selectedScheme[0] = null;
            editNameField.clear();
            editTypeCombo.setValue(SchemeType.CONTROLLED_PRICE.displayName());
            editValueField.clear();
            editDurationPicker.setValue(null);
            editPicker.clearSelection();
            deleteBtn.setDisable(true);
            saveChangesBtn.setDisable(true);
        };

        Consumer<Scheme> selectSchemeIntoForm = scheme -> {
            selectedScheme[0] = scheme;
            if (scheme == null) {
                clearEditForm.run();
                return;
            }
            editNameField.setText(scheme.name());
            editTypeCombo.setValue(scheme.schemeType().displayName());
            editValueField.setText(scheme.rawEditableValue());
            editDurationPicker.setValue(parseStoredDate(scheme.validUntil()));
            editPicker.loadForScheme(scheme);
            deleteBtn.setDisable(false);
            saveChangesBtn.setDisable(false);
        };

        Runnable reloadSchemesList = new Runnable() {
            @Override
            public void run() {
                try {
                    int totalActive = schemeService.countActiveSchemes();
                    activeCountPill.setText(String.valueOf(totalActive));

                    List<Scheme> matches = schemeService.searchActiveSchemes(searchField.getText());
                    cardsListContainer.getChildren().clear();

                    if (matches.isEmpty()) {
                        Label emptyLbl = new Label("No active schemes found. Click '+ Add New Scheme' to create one.");
                        emptyLbl.setWrapText(true);
                        emptyLbl.setStyle("-fx-text-fill: #6b7280; -fx-font-size: 12px; -fx-padding: 16 4;");
                        cardsListContainer.getChildren().add(emptyLbl);
                        clearEditForm.run();
                        return;
                    }

                    Scheme toSelect = matches.get(0);
                    if (selectedScheme[0] != null) {
                        for (Scheme m : matches) {
                            if (m.schemeId().equals(selectedScheme[0].schemeId())) {
                                toSelect = m;
                                break;
                            }
                        }
                    }
                    selectSchemeIntoForm.accept(toSelect);

                    for (Scheme item : matches) {
                        boolean isSelected = selectedScheme[0] != null
                                && item.schemeId().equals(selectedScheme[0].schemeId());
                        VBox card = buildSchemeCard(item, isSelected, () -> {
                            selectedScheme[0] = item;
                            hideFeedback(feedbackLbl);
                            this.run();
                        });
                        cardsListContainer.getChildren().add(card);
                    }

                    if (onSchemesChanged != null) {
                        onSchemesChanged.run();
                    }
                } catch (SQLException ex) {
                    showFeedback(feedbackLbl, "Database error: " + ex.getMessage(), true);
                }
            }
        };

        searchField.textProperty().addListener((obs, oldVal, newVal) -> reloadSchemesList.run());

        saveChangesBtn.setOnAction(e -> {
            if (selectedScheme[0] == null) {
                return;
            }
            try {
                LocalDate pickedDate = editDurationPicker.getValue();
                if (pickedDate == null) {
                    throw new IllegalArgumentException("Please select Duration (Valid Until) from the calendar");
                }
                List<Product> chosenProducts = editPicker.isWholeCategoryMode()
                        ? List.of()
                        : editPicker.getSelectedProducts();
                if (!editPicker.isWholeCategoryMode() && chosenProducts.isEmpty()) {
                    throw new IllegalArgumentException(
                            "Select at least one product, or check 'Apply to entire category instead'");
                }
                String categoryFallback = editPicker.getSelectedFallbackCategory();
                SchemeType chosenType = SchemeType.fromDisplayName(editTypeCombo.getValue());
                Scheme updated = schemeService.updateScheme(
                        selectedScheme[0],
                        editNameField.getText(),
                        chosenType,
                        editValueField.getText(),
                        categoryFallback,
                        DURATION_FORMATTER.format(pickedDate),
                        chosenProducts
                );
                selectedScheme[0] = updated;
                reloadSchemesList.run();
                showFeedback(feedbackLbl, "Scheme changes saved successfully.", false);
            } catch (Exception ex) {
                showFeedback(feedbackLbl, ex.getMessage(), true);
            }
        });

        deleteBtn.setOnAction(e -> {
            if (selectedScheme[0] == null) {
                return;
            }
            try {
                String deletedName = selectedScheme[0].name();
                schemeService.deleteScheme(selectedScheme[0].schemeId());
                selectedScheme[0] = null;
                reloadSchemesList.run();
                showFeedback(feedbackLbl, "Deleted scheme '" + deletedName + "'.", false);
            } catch (SQLException ex) {
                showFeedback(feedbackLbl, "Failed to delete scheme: " + ex.getMessage(), true);
            }
        });

        addNewSchemeBtn.setOnAction(e -> showAddNewSchemeModal(dialog, schemeService, created -> {
            selectedScheme[0] = created;
            searchField.clear();
            reloadSchemesList.run();
            showFeedback(feedbackLbl, "Added new scheme '" + created.name() + "'.", false);
        }));

        root.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                dialog.close();
            }
        });

        reloadSchemesList.run();

        Scene scene = new Scene(root);
        scene.setFill(Color.TRANSPARENT);
        dialog.setScene(scene);
        dialog.showAndWait();
    }

    /**
     * Opens the frameless "Add New Scheme" popup with product search + horizontal category chips.
     */
    public static void showAddNewSchemeModal(
            Window owner,
            SchemeService schemeService,
            Consumer<Scheme> onSchemeAdded
    ) {
        Stage dialog = createFramelessStage(owner);

        VBox root = new VBox(12);
        root.setPrefWidth(560);
        root.setPadding(new Insets(20, 24, 20, 24));
        root.setStyle("-fx-background-color: #ffffff; -fx-background-radius: 16; "
                + "-fx-border-color: #047857; -fx-border-width: 1.5; -fx-border-radius: 16; "
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.30), 24, 0, 0, 8);");

        // Header
        HBox topRow = new HBox(10);
        topRow.setAlignment(Pos.TOP_LEFT);

        VBox headerBox = new VBox(4);
        Label badgePill = new Label("NEW SCHEME");
        badgePill.setStyle("-fx-background-color: #d1fae5; -fx-text-fill: #065f46; -fx-font-size: 9px; "
                + "-fx-font-weight: bold; -fx-background-radius: 10; -fx-padding: 3 8;");
        Label titleLbl = new Label("Add New Scheme");
        titleLbl.setStyle("-fx-text-fill: #022c22; -fx-font-size: 19px; -fx-font-weight: bold;");
        headerBox.getChildren().addAll(badgePill, titleLbl);
        HBox.setHgrow(headerBox, Priority.ALWAYS);

        Button closeBtn = new Button("✕");
        closeBtn.setPrefSize(30, 30);
        closeBtn.setStyle("-fx-background-color: #f3f4f6; -fx-text-fill: #374151; -fx-font-weight: bold; "
                + "-fx-background-radius: 15; -fx-cursor: hand;");
        closeBtn.setOnAction(e -> dialog.close());
        topRow.getChildren().addAll(headerBox, closeBtn);

        // Form Fields
        VBox nameGroup = new VBox(4);
        Label nameLbl = new Label("SCHEME NAME");
        nameLbl.setStyle(LABEL_STYLE);
        TextField nameField = new TextField();
        nameField.setPromptText("e.g. 30kg Urea Maximum Retail Price Scheme");
        nameField.setStyle(INPUT_STYLE);
        nameGroup.getChildren().addAll(nameLbl, nameField);

        GridPane typeValueDurationGrid = createThreeColumnGrid();
        VBox typeGroup = new VBox(4);
        Label typeLbl = new Label("SCHEME TYPE");
        typeLbl.setStyle(LABEL_STYLE);
        ComboBox<String> typeCombo = new ComboBox<>(FXCollections.observableArrayList(
                SchemeType.CONTROLLED_PRICE.displayName(),
                SchemeType.CONTROLLED_QUANTITY.displayName()
        ));
        typeCombo.setMaxWidth(Double.MAX_VALUE);
        typeCombo.setValue(SchemeType.CONTROLLED_PRICE.displayName());
        typeCombo.setStyle(INPUT_STYLE);
        typeGroup.getChildren().addAll(typeLbl, typeCombo);

        VBox valueGroup = new VBox(4);
        Label valueLbl = new Label("VALUE (RETAIL PRICE - LKR)");
        valueLbl.setStyle(LABEL_STYLE);
        TextField valueField = new TextField();
        valueField.setPromptText("e.g. 2000.00");
        valueField.setStyle(INPUT_STYLE);
        valueGroup.getChildren().addAll(valueLbl, valueField);

        bindDynamicValuePrompt(typeCombo, valueLbl, valueField);

        VBox durationGroup = new VBox(4);
        Label durationLbl = new Label("VALID UNTIL");
        durationLbl.setStyle(LABEL_STYLE);
        DatePicker durationPicker = createCalendarOnlyDatePicker();
        durationGroup.getChildren().addAll(durationLbl, durationPicker);

        typeValueDurationGrid.add(typeGroup, 0, 0);
        typeValueDurationGrid.add(valueGroup, 1, 0);
        typeValueDurationGrid.add(durationGroup, 2, 0);

        // Product Search + Horizontally Scrollable Category Chips
        ProductTargetingPicker addPicker = new ProductTargetingPicker(schemeService, 175);

        Label errorLbl = new Label();
        errorLbl.setWrapText(true);
        errorLbl.setVisible(false);
        errorLbl.setManaged(false);

        HBox footerRow = new HBox(10);
        footerRow.setAlignment(Pos.CENTER_RIGHT);

        Button backBtn = new Button("Back");
        backBtn.setStyle("-fx-background-color: #e5e7eb; -fx-text-fill: #1f2937; -fx-font-size: 12px; "
                + "-fx-font-weight: bold; -fx-background-radius: 8; -fx-padding: 9 18; -fx-cursor: hand;");
        backBtn.setOnAction(e -> dialog.close());

        Button addBtn = new Button("⊕  Add Scheme");
        addBtn.setStyle("-fx-background-color: #052e24; -fx-text-fill: #ffffff; -fx-font-size: 12px; "
                + "-fx-font-weight: bold; -fx-background-radius: 8; -fx-padding: 9 18; -fx-cursor: hand;");

        Runnable submitNewScheme = () -> {
            try {
                LocalDate pickedDate = durationPicker.getValue();
                if (pickedDate == null) {
                    throw new IllegalArgumentException("Please select Duration (Valid Until) from the calendar");
                }
                List<Product> chosenProducts = addPicker.isWholeCategoryMode()
                        ? List.of()
                        : addPicker.getSelectedProducts();
                if (!addPicker.isWholeCategoryMode() && chosenProducts.isEmpty()) {
                    throw new IllegalArgumentException(
                            "Select at least one product, or check 'Apply to entire category instead'");
                }
                SchemeType chosenType = SchemeType.fromDisplayName(typeCombo.getValue());
                Scheme created = schemeService.createScheme(
                        nameField.getText(),
                        chosenType,
                        valueField.getText(),
                        addPicker.getSelectedFallbackCategory(),
                        DURATION_FORMATTER.format(pickedDate),
                        chosenProducts
                );
                dialog.close();
                if (onSchemeAdded != null) {
                    onSchemeAdded.accept(created);
                }
            } catch (Exception ex) {
                showFeedback(errorLbl, ex.getMessage(), true);
            }
        };

        addBtn.setOnAction(e -> submitNewScheme.run());
        root.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                dialog.close();
            }
        });

        footerRow.getChildren().addAll(backBtn, addBtn);
        root.getChildren().addAll(topRow, nameGroup, typeValueDurationGrid, addPicker.container, errorLbl, footerRow);

        Scene scene = new Scene(root);
        scene.setFill(Color.TRANSPARENT);
        dialog.setScene(scene);
        dialog.showAndWait();
    }

    /**
     * Reusable product-level "Applicable To" picker containing:
     * - Search bar (name, barcode, SKU, batch, or category keywords)
     * - Horizontally scrollable multi-select category filter chips ("All" + catalog categories)
     * - Removable chips showing currently selected products
     * - Scrollable product results list with toggle selection
     * - Optional "Apply to entire category instead" fallback toggle
     */
    private static final class ProductTargetingPicker {

        final VBox container = new VBox(8);

        private final SchemeService schemeService;
        private final TextField searchField = new TextField();
        private final HBox categoryChipsBox = new HBox(6);
        private final FlowPane selectedChipsPane = new FlowPane(6, 6);
        private final VBox resultsContainer = new VBox(6);
        private final ScrollPane resultsScroll = new ScrollPane(resultsContainer);
        private final CheckBox wholeCategoryCheck = new CheckBox("Apply to entire category instead");
        private final ComboBox<String> fallbackCategoryCombo = new ComboBox<>();
        private final VBox productSearchSection = new VBox(7);

        private final Set<String> selectedCategories = new LinkedHashSet<>();
        private final Map<String, Product> selectedProductsById = new LinkedHashMap<>();
        private final Label selectedCountLbl = new Label("Selected Products (0)");

        ProductTargetingPicker(SchemeService schemeService, double resultsPrefHeight) {
            this.schemeService = schemeService;

            HBox headerRow = new HBox(8);
            headerRow.setAlignment(Pos.CENTER_LEFT);
            Label titleLbl = new Label("APPLICABLE TO PRODUCTS");
            titleLbl.setStyle(LABEL_STYLE);
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            wholeCategoryCheck.setStyle("-fx-text-fill: #4b5563; -fx-font-size: 10px; -fx-cursor: hand;");
            headerRow.getChildren().addAll(titleLbl, spacer, wholeCategoryCheck);

            // Search bar
            searchField.setPromptText("🔍 Search by product name, barcode, batch, or keyword (e.g. 30kg Urea)...");
            searchField.setStyle("-fx-background-color: #ffffff; -fx-border-color: #10b981; -fx-border-width: 1.2; "
                    + "-fx-border-radius: 8; -fx-background-radius: 8; -fx-padding: 8 12; -fx-font-size: 12px;");
            searchField.textProperty().addListener((obs, o, n) -> refreshSearchResults());

            // Horizontally scrollable category chips bar
            categoryChipsBox.setAlignment(Pos.CENTER_LEFT);
            categoryChipsBox.setPadding(new Insets(2, 2, 4, 2));
            ScrollPane chipScroll = new ScrollPane(categoryChipsBox);
            chipScroll.setFitToHeight(true);
            chipScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            chipScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
            chipScroll.setPrefHeight(36);
            chipScroll.setMinHeight(36);
            chipScroll.setStyle("-fx-background: transparent; -fx-background-color: transparent; -fx-border-color: transparent;");

            // Selected products removable chips
            selectedCountLbl.setStyle("-fx-text-fill: #065f46; -fx-font-size: 10px; -fx-font-weight: bold;");
            selectedChipsPane.setStyle("-fx-background-color: #f0fdf4; -fx-border-color: #bbf7d0; "
                    + "-fx-border-radius: 8; -fx-background-radius: 8; -fx-padding: 6 8;");

            // Scrollable search results
            resultsContainer.setFillWidth(true);
            resultsScroll.setFitToWidth(true);
            resultsScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            resultsScroll.setPrefHeight(resultsPrefHeight);
            resultsScroll.setMinHeight(120);
            resultsScroll.setStyle("-fx-background-color: #f9fafb; -fx-background: #f9fafb; "
                    + "-fx-border-color: #e5e7eb; -fx-border-radius: 8; -fx-background-radius: 8;");
            VBox.setVgrow(resultsScroll, Priority.ALWAYS);

            productSearchSection.getChildren().addAll(
                    searchField, chipScroll, selectedCountLbl, selectedChipsPane, resultsScroll
            );
            VBox.setVgrow(productSearchSection, Priority.ALWAYS);

            // Fallback whole-category ComboBox (shown only when toggle is checked)
            fallbackCategoryCombo.setMaxWidth(Double.MAX_VALUE);
            fallbackCategoryCombo.setStyle(INPUT_STYLE);
            fallbackCategoryCombo.setVisible(false);
            fallbackCategoryCombo.setManaged(false);

            wholeCategoryCheck.selectedProperty().addListener((obs, oldVal, isCategoryMode) -> {
                productSearchSection.setVisible(!isCategoryMode);
                productSearchSection.setManaged(!isCategoryMode);
                fallbackCategoryCombo.setVisible(isCategoryMode);
                fallbackCategoryCombo.setManaged(isCategoryMode);
            });

            container.getChildren().addAll(headerRow, fallbackCategoryCombo, productSearchSection);
            VBox.setVgrow(container, Priority.ALWAYS);

            reloadCategories();
            renderSelectedChips();
            refreshSearchResults();
        }

        boolean isWholeCategoryMode() {
            return wholeCategoryCheck.isSelected();
        }

        List<Product> getSelectedProducts() {
            return new ArrayList<>(selectedProductsById.values());
        }

        String getSelectedFallbackCategory() {
            String value = fallbackCategoryCombo.getValue();
            return (value != null && !value.isBlank()) ? value : Scheme.DEFAULT_CATEGORIES.get(0);
        }

        void clearSelection() {
            selectedCategories.clear();
            selectedProductsById.clear();
            searchField.clear();
            wholeCategoryCheck.setSelected(false);
            reloadCategories();
            renderSelectedChips();
            refreshSearchResults();
        }

        void loadForScheme(Scheme scheme) {
            selectedCategories.clear();
            selectedProductsById.clear();
            searchField.clear();
            reloadCategories();

            try {
                List<SchemeProductTarget> targets = schemeService.getSchemeTargetProducts(scheme.schemeId());
                if (targets.isEmpty()) {
                    wholeCategoryCheck.setSelected(true);
                    if (!fallbackCategoryCombo.getItems().contains(scheme.applicableTo())) {
                        fallbackCategoryCombo.getItems().add(scheme.applicableTo());
                    }
                    fallbackCategoryCombo.setValue(scheme.applicableTo());
                } else {
                    wholeCategoryCheck.setSelected(false);
                    Map<String, Product> catalogById = new LinkedHashMap<>();
                    for (Product p : schemeService.getAvailableProducts()) {
                        catalogById.put(p.productId(), p);
                    }
                    for (SchemeProductTarget target : targets) {
                        Product matched = catalogById.get(target.productId());
                        if (matched != null) {
                            selectedProductsById.put(matched.productId(), matched);
                        } else {
                            selectedProductsById.put(
                                    target.productId(),
                                    new Product(
                                            target.productId(), target.barcode(), "",
                                            target.productName(), "", "unit",
                                            BigDecimal.ZERO, false, scheme.schemeId()
                                    )
                            );
                        }
                    }
                }
            } catch (SQLException ex) {
                wholeCategoryCheck.setSelected(true);
            }

            renderSelectedChips();
            refreshSearchResults();
        }

        private void reloadCategories() {
            List<String> categories = loadCategoriesSafely(schemeService);
            String prevFallback = fallbackCategoryCombo.getValue();
            fallbackCategoryCombo.getItems().setAll(categories);
            if (prevFallback != null && categories.contains(prevFallback)) {
                fallbackCategoryCombo.setValue(prevFallback);
            } else {
                fallbackCategoryCombo.setValue(categories.get(0));
            }
            renderCategoryChips(categories);
        }

        private void renderCategoryChips(List<String> categories) {
            categoryChipsBox.getChildren().clear();

            Button allChip = new Button("All");
            allChip.setStyle(selectedCategories.isEmpty() ? CHIP_ACTIVE_STYLE : CHIP_INACTIVE_STYLE);
            allChip.setOnAction(e -> {
                selectedCategories.clear();
                renderCategoryChips(categories);
                refreshSearchResults();
            });
            categoryChipsBox.getChildren().add(allChip);

            for (String category : categories) {
                boolean active = selectedCategories.contains(category);
                Button chip = new Button(category);
                chip.setStyle(active ? CHIP_ACTIVE_STYLE : CHIP_INACTIVE_STYLE);
                chip.setOnAction(e -> {
                    if (selectedCategories.contains(category)) {
                        selectedCategories.remove(category);
                    } else {
                        selectedCategories.add(category);
                    }
                    renderCategoryChips(categories);
                    refreshSearchResults();
                });
                categoryChipsBox.getChildren().add(chip);
            }
        }

        private void renderSelectedChips() {
            selectedChipsPane.getChildren().clear();
            selectedCountLbl.setText("Selected Products (" + selectedProductsById.size() + ")");

            if (selectedProductsById.isEmpty()) {
                Label noneLbl = new Label("No specific products selected yet. Click items below to attach.");
                noneLbl.setStyle("-fx-text-fill: #6b7280; -fx-font-size: 10px;");
                selectedChipsPane.getChildren().add(noneLbl);
                return;
            }

            for (Product product : selectedProductsById.values()) {
                HBox pill = new HBox(5);
                pill.setAlignment(Pos.CENTER_LEFT);
                pill.setStyle("-fx-background-color: #065f46; -fx-background-radius: 12; -fx-padding: 3 8;");

                Label lbl = new Label(product.name());
                lbl.setStyle("-fx-text-fill: #ffffff; -fx-font-size: 10px; -fx-font-weight: bold;");

                Button removeBtn = new Button("✕");
                removeBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: #a7f3d0; "
                        + "-fx-font-size: 9px; -fx-font-weight: bold; -fx-padding: 0 2; -fx-cursor: hand;");
                removeBtn.setOnAction(e -> {
                    selectedProductsById.remove(product.productId());
                    renderSelectedChips();
                    refreshSearchResults();
                });

                pill.getChildren().addAll(lbl, removeBtn);
                selectedChipsPane.getChildren().add(pill);
            }
        }

        private void refreshSearchResults() {
            resultsContainer.getChildren().clear();
            try {
                List<Product> matches = schemeService.searchProducts(searchField.getText(), selectedCategories);
                if (matches.isEmpty()) {
                    Label emptyLbl = new Label("No matching products found. Try another keyword or category chip.");
                    emptyLbl.setWrapText(true);
                    emptyLbl.setStyle("-fx-text-fill: #6b7280; -fx-font-size: 11px; -fx-padding: 12;");
                    resultsContainer.getChildren().add(emptyLbl);
                    return;
                }

                for (Product product : matches) {
                    boolean isSelected = selectedProductsById.containsKey(product.productId());
                    HBox row = buildProductResultRow(product, isSelected, () -> {
                        if (selectedProductsById.containsKey(product.productId())) {
                            selectedProductsById.remove(product.productId());
                        } else {
                            selectedProductsById.put(product.productId(), product);
                        }
                        renderSelectedChips();
                        refreshSearchResults();
                    });
                    resultsContainer.getChildren().add(row);
                }
            } catch (SQLException ex) {
                Label errLbl = new Label("Failed to search products: " + ex.getMessage());
                errLbl.setStyle("-fx-text-fill: #b91c1c; -fx-font-size: 11px; -fx-padding: 10;");
                resultsContainer.getChildren().add(errLbl);
            }
        }

        private static HBox buildProductResultRow(Product product, boolean selected, Runnable onToggle) {
            HBox row = new HBox(10);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(7, 10, 7, 10));
            row.setStyle("-fx-background-radius: 8; -fx-border-radius: 8; -fx-cursor: hand; "
                    + (selected
                            ? "-fx-background-color: #ecfdf5; -fx-border-color: #10b981; -fx-border-width: 1.3;"
                            : "-fx-background-color: #ffffff; -fx-border-color: #e5e7eb; -fx-border-width: 1.0;"));

            Label tick = new Label(selected ? "☑" : "☐");
            tick.setStyle("-fx-text-fill: " + (selected ? "#047857;" : "#9ca3af;") + " -fx-font-size: 14px;");

            VBox info = new VBox(2);
            HBox.setHgrow(info, Priority.ALWAYS);
            Label nameLbl = new Label(product.name());
            nameLbl.setStyle("-fx-text-fill: #111827; -fx-font-size: 11px; -fx-font-weight: bold;");

            String meta = product.category()
                    + (product.batchNo() != null && !product.batchNo().isBlank() ? " • " + product.batchNo() : "")
                    + (product.barcode() != null && !product.barcode().isBlank() ? " • " + product.barcode() : "");
            Label metaLbl = new Label(meta);
            metaLbl.setStyle("-fx-text-fill: #6b7280; -fx-font-size: 10px;");
            info.getChildren().addAll(nameLbl, metaLbl);

            BigDecimal price = product.unitPrice() != null
                    ? product.unitPrice().setScale(2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
            Label priceLbl = new Label("Rs. " + new DecimalFormat("#,##0.00").format(price));
            priceLbl.setStyle("-fx-text-fill: #065f46; -fx-font-size: 11px; -fx-font-weight: bold;");

            row.getChildren().addAll(tick, info, priceLbl);
            row.setOnMouseClicked(e -> onToggle.run());
            return row;
        }
    }

    /**
     * Creates a read-only DatePicker so duration must be chosen via the popup calendar menu
     * rather than typed directly into the input box.
     */
    private static DatePicker createCalendarOnlyDatePicker() {
        DatePicker picker = new DatePicker();
        picker.setEditable(false);
        picker.setPromptText("Select date...");
        picker.setMaxWidth(Double.MAX_VALUE);
        picker.setPrefHeight(34);
        picker.setStyle(DATE_PICKER_STYLE);

        picker.setConverter(new StringConverter<>() {
            @Override
            public String toString(LocalDate date) {
                return date != null ? DURATION_FORMATTER.format(date) : "";
            }

            @Override
            public LocalDate fromString(String text) {
                return parseStoredDate(text);
            }
        });

        picker.setDayCellFactory(dp -> new DateCell() {
            @Override
            public void updateItem(LocalDate item, boolean empty) {
                super.updateItem(item, empty);
                if (item != null && item.isBefore(LocalDate.now())) {
                    setDisable(true);
                    setStyle("-fx-background-color: #f3f4f6; -fx-text-fill: #9ca3af;");
                }
            }
        });

        picker.getEditor().setStyle("-fx-background-color: transparent; -fx-cursor: hand;");
        picker.getEditor().setOnMouseClicked(e -> {
            if (!picker.isShowing()) {
                picker.show();
            }
        });
        return picker;
    }

    private static LocalDate parseStoredDate(String rawDate) {
        if (rawDate == null || rawDate.isBlank()) {
            return null;
        }
        String trimmed = rawDate.trim();
        for (DateTimeFormatter fmt : FALLBACK_DATE_FORMATTERS) {
            try {
                return LocalDate.parse(trimmed, fmt);
            } catch (DateTimeParseException ignored) {
                // try next format
            }
        }
        return null;
    }

    private static VBox buildSchemeCard(Scheme scheme, boolean selected, Runnable onSelect) {
        VBox card = new VBox(8);
        card.setPadding(new Insets(12, 14, 12, 14));
        card.setStyle("-fx-background-color: #ffffff; -fx-background-radius: 10; -fx-border-radius: 10; -fx-cursor: hand; "
                + (selected
                        ? "-fx-border-color: #065f46; -fx-border-width: 1.8;"
                        : "-fx-border-color: #e5e7eb; -fx-border-width: 1.0;"));

        HBox nameRow = new HBox(6);
        nameRow.setAlignment(Pos.CENTER_LEFT);
        Label dot = new Label("●");
        dot.setStyle("-fx-text-fill: #10b981; -fx-font-size: 10px;");
        Label nameLbl = new Label(scheme.name());
        nameLbl.setWrapText(true);
        nameLbl.setStyle("-fx-text-fill: #111827; -fx-font-size: 13px; -fx-font-weight: bold;");
        nameRow.getChildren().addAll(dot, nameLbl);

        HBox pillsRow = new HBox(6);
        pillsRow.setAlignment(Pos.CENTER_LEFT);
        Label typeBadge = new Label(scheme.schemeType().displayName());
        typeBadge.setStyle("-fx-background-color: #f3f4f6; -fx-text-fill: #374151; -fx-font-size: 10px; "
                + "-fx-font-weight: bold; -fx-background-radius: 6; -fx-padding: 2 8;");
        Label appBadge = new Label(scheme.applicableTo());
        appBadge.setStyle("-fx-background-color: #ecfdf5; -fx-text-fill: #047857; -fx-font-size: 10px; "
                + "-fx-font-weight: bold; -fx-background-radius: 6; -fx-padding: 2 8;");
        pillsRow.getChildren().addAll(typeBadge, appBadge);

        Region divider = new Region();
        divider.setPrefHeight(1);
        divider.setStyle("-fx-background-color: #f3f4f6;");

        HBox bottomRow = new HBox(8);
        bottomRow.setAlignment(Pos.CENTER_LEFT);
        Label valueLbl = new Label(scheme.formattedValue());
        valueLbl.setStyle("-fx-text-fill: #111827; -fx-font-size: 12px; -fx-font-weight: bold;");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label validLbl = new Label("Valid until " + scheme.validUntil());
        validLbl.setStyle("-fx-text-fill: #4b5563; -fx-font-size: 11px; -fx-font-weight: bold;");
        bottomRow.getChildren().addAll(valueLbl, spacer, validLbl);

        card.getChildren().addAll(nameRow, pillsRow, divider, bottomRow);
        card.setOnMouseClicked(e -> onSelect.run());
        return card;
    }

    private static void bindDynamicValuePrompt(
            ComboBox<String> typeCombo,
            Label valueHeaderLabel,
            TextField valueField
    ) {
        Runnable updatePrompt = () -> {
            SchemeType type = SchemeType.fromDisplayName(typeCombo.getValue());
            if (type == SchemeType.CONTROLLED_QUANTITY) {
                valueHeaderLabel.setText("VALUE (MAX QUANTITY)");
                valueField.setPromptText("e.g. 12");
            } else {
                valueHeaderLabel.setText("VALUE (RETAIL PRICE - LKR)");
                valueField.setPromptText("e.g. 2000.00");
            }
        };
        typeCombo.valueProperty().addListener((obs, oldVal, newVal) -> updatePrompt.run());
        updatePrompt.run();
    }

    private static GridPane createThreeColumnGrid() {
        GridPane grid = new GridPane();
        grid.setHgap(10);
        ColumnConstraints c1 = new ColumnConstraints();
        c1.setPercentWidth(34);
        ColumnConstraints c2 = new ColumnConstraints();
        c2.setPercentWidth(33);
        ColumnConstraints c3 = new ColumnConstraints();
        c3.setPercentWidth(33);
        grid.getColumnConstraints().addAll(c1, c2, c3);
        return grid;
    }

    private static void showFeedback(Label label, String text, boolean isError) {
        label.setText(text);
        label.setStyle(isError
                ? "-fx-background-color: #fee2e2; -fx-text-fill: #b91c1c; -fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 6 10; -fx-background-radius: 6;"
                : "-fx-background-color: #d1fae5; -fx-text-fill: #065f46; -fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 6 10; -fx-background-radius: 6;");
        label.setVisible(true);
        label.setManaged(true);
    }

    private static void hideFeedback(Label label) {
        label.setVisible(false);
        label.setManaged(false);
    }

    private static List<String> loadCategoriesSafely(SchemeService schemeService) {
        if (schemeService != null) {
            try {
                List<String> loaded = schemeService.getAvailableProductCategories();
                if (loaded != null && !loaded.isEmpty()) {
                    return loaded;
                }
            } catch (SQLException ignored) {
                // Fall back to base catalog categories if SQLite query fails
            }
        }
        return Scheme.DEFAULT_CATEGORIES;
    }

    private static Stage createFramelessStage(Window owner) {
        Stage dialog = new Stage(StageStyle.TRANSPARENT);
        dialog.initModality(Modality.APPLICATION_MODAL);
        if (owner != null) {
            dialog.initOwner(owner);
        }
        return dialog;
    }
}
