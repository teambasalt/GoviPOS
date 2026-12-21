package com.govipos.cashier.presentation;

import com.govipos.cashier.infrastructure.persistence.DatabaseManager;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * GoviPOS Cashier Dashboard JavaFX Application Entrypoint.
 */
public class CashierApp extends Application {

    @Override
    public void start(Stage primaryStage) throws Exception {
        DatabaseManager dbManager = new DatabaseManager();
        dbManager.runMigrations();

        FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/govipos/cashier/shell/CashierShell.fxml"));
        Parent root = loader.load();

        Scene scene = new Scene(root, 1280, 800);
        scene.getStylesheets().add(getClass().getResource("/Styles/theme.css").toExternalForm());
        scene.getStylesheets().add(getClass().getResource("/Styles/cashier.css").toExternalForm());

        primaryStage.setTitle("GoviPOS - Cashier Dashboard");
        primaryStage.setScene(scene);
        primaryStage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
