package com.example.systempractice;

import java.io.IOException;
import javafx.application.Application;
import javafx.stage.Stage;

public class MainApplication extends Application {
    @Override
    public void start(Stage stage) throws IOException {
        stage.setTitle("Boarding House Management System");
        stage.setMinWidth(420);
        stage.setMinHeight(520);
        Ui.show(stage, "login_page.fxml");
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
