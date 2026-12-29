package com.govipos.cashier.presentation;

import com.govipos.cashier.application.service.ConnectivityMonitorService;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.layout.HBox;

/**
 * Controller for the Cashier Dashboard top bar Online/Offline indicator button.
 * Turns green ("Online") when internet access is available and gray ("Offline") when disconnected.
 */
public class TopBarController {

    private static final String ONLINE_STYLE =
            "-fx-background-color: #10b981; -fx-text-fill: #ffffff; -fx-font-size: 12px; "
            + "-fx-font-weight: bold; -fx-background-radius: 16; -fx-padding: 6 16; -fx-cursor: hand;";

    private static final String OFFLINE_STYLE =
            "-fx-background-color: #6b7280; -fx-text-fill: #ffffff; -fx-font-size: 12px; "
            + "-fx-font-weight: bold; -fx-background-radius: 16; -fx-padding: 6 16; -fx-cursor: hand;";

    @FXML private HBox topBarContent;
    @FXML private Button connectivityStatusBtn;

    private CashierSessionContext sessionContext;
    private ConnectivityMonitorService monitorService;

    public void init(CashierSessionContext sessionContext, ConnectivityMonitorService monitorService) {
        this.sessionContext = sessionContext;
        this.monitorService = monitorService;

        this.sessionContext.onlineProperty().addListener((obs, oldVal, isOnline) ->
                applyStatusStyle(Boolean.TRUE.equals(isOnline)));
        applyStatusStyle(this.sessionContext.isOnline());

        if (this.monitorService != null) {
            this.monitorService.start(isOnline ->
                    Platform.runLater(() -> this.sessionContext.setOnline(isOnline)));
            installShutdownOnWindowClose();
        }
    }

    @FXML
    private void onManualRefresh() {
        if (monitorService == null || sessionContext == null) {
            return;
        }
        monitorService.checkNow().thenAccept(isOnline ->
                Platform.runLater(() -> sessionContext.setOnline(isOnline)));
    }

    private void applyStatusStyle(boolean isOnline) {
        if (connectivityStatusBtn == null) {
            return;
        }
        connectivityStatusBtn.setText(isOnline ? "● Online" : "● Offline");
        connectivityStatusBtn.setStyle(isOnline ? ONLINE_STYLE : OFFLINE_STYLE);
    }

    private void installShutdownOnWindowClose() {
        if (topBarContent == null) {
            return;
        }
        topBarContent.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                newScene.windowProperty().addListener((wObs, oldWin, newWin) -> {
                    if (newWin != null) {
                        newWin.setOnHidden(e -> {
                            if (monitorService != null) {
                                monitorService.stop();
                            }
                        });
                    }
                });
            }
        });
    }
}
