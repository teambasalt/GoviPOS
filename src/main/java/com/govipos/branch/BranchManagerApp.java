package com.govipos.branch;

import com.govipos.cashier.infrastructure.persistence.DatabaseManager;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * JavaFX Application entrypoint for testing/running the GoviPOS Branch Manager Dashboard.
 */
public class BranchManagerApp extends Application {

    @Override
    public void start(Stage primaryStage) throws Exception {
        DatabaseManager dbManager = new DatabaseManager();
        dbManager.runMigrations();

        FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/govipos/branch/BranchManagerShell.fxml"));
        Parent root = loader.load();

        primaryStage.setTitle("GoviPOS - Branch Manager Dashboard");
        primaryStage.setScene(new Scene(root, 1280, 800));
        primaryStage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
