package com.example.systempractice;

import java.io.IOException;
import java.sql.SQLException;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

public class MainController {
    private final AccountService accounts = new AccountService(database_server::getConnection);
    @FXML private VBox loginPane;
    @FXML private VBox signupPane;
    @FXML private TextField usernameField;
    @FXML private PasswordField passwordField;
    @FXML private TextField signupUsernameField;
    @FXML private TextField signupEmailField;
    @FXML private PasswordField signupPasswordField;
    @FXML private PasswordField signupConfirmPasswordField;
    @FXML private Label loginErrorLabel;
    @FXML private Label errorLabel;

    @FXML private void onLoginButtonClick() {
        String email = usernameField.getText().trim();
        String password = passwordField.getText();
        loginErrorLabel.setVisible(false);
        if (email.isEmpty() || password.isEmpty()) {
            show(loginErrorLabel, "Email and password must not be empty.");
            return;
        }
        try {
            if (!accounts.login(email, password)) {
                show(loginErrorLabel, "Incorrect email or password.");
                return;
            }
            email = AccountService.normalizeEmail(email);
            passwordField.clear();
            FXMLLoader loader = new FXMLLoader(getClass().getResource("tenant.fxml"));
            Parent page = loader.load();
            TenantController controller = loader.getController();
            controller.setEmail(email);
            Stage stage = (Stage) usernameField.getScene().getWindow();
            Scene tenantScene = new Scene(page, 640, 700);
            tenantScene.getStylesheets().add(getClass().getResource("styles.css").toExternalForm());
            stage.setScene(tenantScene);
        } catch (SQLException e) {
            show(loginErrorLabel, databaseError("login", e));
        } catch (IOException e) {
            show(loginErrorLabel, "Unable to open the tenant page.");
        }
    }

    @FXML protected void onLabelClick() {
        loginPane.setVisible(false); loginPane.setManaged(false);
        signupPane.setVisible(true); signupPane.setManaged(true);
        loginErrorLabel.setVisible(false);
    }

    @FXML protected void onBackToLoginClick() {
        signupPane.setVisible(false); signupPane.setManaged(false);
        loginPane.setVisible(true); loginPane.setManaged(true);
        errorLabel.setVisible(false);
    }

    @FXML private void onSignupButtonClick() {
        errorLabel.setVisible(false);
        String password = signupPasswordField.getText();
        if (!password.equals(signupConfirmPasswordField.getText())) {
            show(errorLabel, "Passwords do not match.");
            return;
        }
        try {
            AccountService.SignupResult result = accounts.signup(signupEmailField.getText(), signupUsernameField.getText(), password);
            switch (result) {
                case INVALID_EMAIL -> show(errorLabel, "Enter a valid email address.");
                case INVALID_USERNAME -> show(errorLabel, "Enter a username of up to 100 characters.");
                case INVALID_PASSWORD -> show(errorLabel, "Password must be 8 to 256 characters.");
                case USERNAME_TAKEN -> show(errorLabel, "Username is already taken.");
                case EMAIL_TAKEN -> show(errorLabel, "Email is already registered.");
                case CREATED -> {
                    usernameField.setText(signupEmailField.getText().trim());
                    signupPasswordField.clear(); signupConfirmPasswordField.clear();
                    onBackToLoginClick();
                    show(loginErrorLabel, "Account created. Please log in.");
                }
            }
        } catch (SQLException e) {
            show(errorLabel, databaseError("create the account", e));
        }
    }

    private String databaseError(String action, SQLException error) {
        String state = error.getSQLState();
        if ("08001".equals(state) || "08003".equals(state) || "08006".equals(state)) {
            return "Unable to " + action + ": MySQL is not reachable.";
        }
        if ("28000".equals(state)) {
            return "Unable to " + action + ": the configured MySQL user or password is incorrect.";
        }
        if ("42000".equals(state) || "2F000".equals(state)) {
            return "Unable to " + action + ": the configured MySQL user lacks the required permission.";
        }
        if (error.getMessage().toLowerCase().contains("credentials")) {
            return "Unable to " + action + ": database environment variables are not configured.";
        }
        return "Unable to " + action + ": " + error.getMessage();
    }

    private void show(Label label, String message) { label.setText(message); label.setVisible(true); }
}
