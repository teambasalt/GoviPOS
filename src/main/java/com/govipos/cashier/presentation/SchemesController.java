package com.govipos.cashier.presentation;

import com.govipos.cashier.domain.model.Scheme;
import com.govipos.common.schemes.SchemeService;
import java.sql.SQLException;
import java.util.List;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Read-only JavaFX controller for the Cashier Dashboard Schemes panel (schemesPane).
 * Displays active schemes configured in the Branch Manager Dashboard (name, description, valid until)
 * and keeps CashierSessionContext.getActiveSchemes() synchronized for automatic checkout application.
 */
public class SchemesController {

    @FXML private VBox schemesRoot;
    @FXML private Label schemeCountBadge;
    @FXML private ScrollPane schemesScrollPane;
    @FXML private VBox schemesCardsBox;

    private CashierSessionContext sessionContext;
    private SchemeService schemeService;

    public void init(CashierSessionContext sessionContext, SchemeService schemeService) {
        this.sessionContext = sessionContext;
        this.schemeService = schemeService;

        refreshActiveSchemes();
        installWindowFocusAutoRefresh();
    }

    /**
     * Reloads all currently active schemes from SQLite into both CashierSessionContext and the UI cards.
     */
    public void refreshActiveSchemes() {
        if (schemeService == null || schemesCardsBox == null) {
            return;
        }
        try {
            List<Scheme> activeSchemes = schemeService.getActiveSchemes();
            if (sessionContext != null) {
                sessionContext.getActiveSchemes().setAll(activeSchemes);
            }
            if (schemeCountBadge != null) {
                schemeCountBadge.setText(String.valueOf(activeSchemes.size()));
            }
            renderSchemeCards(activeSchemes);
        } catch (SQLException ex) {
            renderErrorState("Unable to load active schemes: " + ex.getMessage());
        }
    }

    private void renderSchemeCards(List<Scheme> schemes) {
        schemesCardsBox.getChildren().clear();

        if (schemes.isEmpty()) {
            VBox emptyCard = new VBox(4.0);
            emptyCard.setAlignment(Pos.CENTER_LEFT);
            emptyCard.setPadding(new Insets(12));
            emptyCard.setStyle("-fx-background-color: rgba(255, 255, 255, 0.12); -fx-background-radius: 10;");

            Label emptyTitle = new Label("No active schemes available");
            emptyTitle.setStyle("-fx-text-fill: #ecfdf5; -fx-font-size: 12px; -fx-font-weight: bold;");
            Label emptySub = new Label("Schemes added by the Branch Manager will appear here automatically.");
            emptySub.setWrapText(true);
            emptySub.setStyle("-fx-text-fill: #a7f3d0; -fx-font-size: 11px;");

            emptyCard.getChildren().addAll(emptyTitle, emptySub);
            schemesCardsBox.getChildren().add(emptyCard);
            return;
        }

        for (Scheme scheme : schemes) {
            schemesCardsBox.getChildren().add(buildReadOnlySchemeCard(scheme));
        }
    }

    private VBox buildReadOnlySchemeCard(Scheme scheme) {
        VBox card = new VBox(6.0);
        card.setPadding(new Insets(10, 12, 10, 12));
        card.setStyle("-fx-background-color: #ffffff; -fx-background-radius: 10; "
                + "-fx-border-color: #6ee7b7; -fx-border-width: 1.0; -fx-border-radius: 10;");

        // 1) Scheme Name Row
        HBox titleRow = new HBox(6.0);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        Label activeDot = new Label("●");
        activeDot.setStyle("-fx-text-fill: #059669; -fx-font-size: 10px;");
        Label nameLbl = new Label(scheme.name());
        nameLbl.setWrapText(true);
        nameLbl.setStyle("-fx-text-fill: #064e3b; -fx-font-size: 12px; -fx-font-weight: bold;");
        titleRow.getChildren().addAll(activeDot, nameLbl);

        // 2) Scheme Description
        String description = (scheme.conditionDesc() != null && !scheme.conditionDesc().isBlank())
                ? scheme.conditionDesc()
                : scheme.schemeType().displayName() + ": " + scheme.formattedValue()
                        + " • Applicable to " + scheme.applicableTo();
        Label descLbl = new Label(description);
        descLbl.setWrapText(true);
        descLbl.setStyle("-fx-text-fill: #374151; -fx-font-size: 11px;");

        Region divider = new Region();
        divider.setPrefHeight(1.0);
        divider.setStyle("-fx-background-color: #e5e7eb;");

        // 3) Category Badge & Valid Until [Date]
        HBox footerRow = new HBox(6.0);
        footerRow.setAlignment(Pos.CENTER_LEFT);

        Label categoryBadge = new Label(scheme.applicableTo());
        categoryBadge.setStyle("-fx-background-color: #ecfdf5; -fx-text-fill: #047857; "
                + "-fx-font-size: 10px; -fx-font-weight: bold; -fx-background-radius: 6; -fx-padding: 2 7;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label validUntilLbl = new Label("Valid until " + scheme.validUntil());
        validUntilLbl.setStyle("-fx-text-fill: #065f46; -fx-font-size: 10px; -fx-font-weight: bold;");

        footerRow.getChildren().addAll(categoryBadge, spacer, validUntilLbl);

        card.getChildren().addAll(titleRow, descLbl, divider, footerRow);
        return card;
    }

    private void renderErrorState(String message) {
        schemesCardsBox.getChildren().clear();
        Label errLbl = new Label(message);
        errLbl.setWrapText(true);
        errLbl.setStyle("-fx-text-fill: #fecaca; -fx-font-size: 11px; -fx-font-weight: bold;");
        schemesCardsBox.getChildren().add(errLbl);
    }

    private void installWindowFocusAutoRefresh() {
        if (schemesRoot == null) {
            return;
        }
        schemesRoot.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                newScene.windowProperty().addListener((wObs, oldWin, newWin) -> {
                    if (newWin != null) {
                        newWin.focusedProperty().addListener((fObs, wasFocused, isFocused) -> {
                            if (Boolean.TRUE.equals(isFocused)) {
                                refreshActiveSchemes();
                            }
                        });
                    }
                });
            }
        });
    }
}
