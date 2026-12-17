package com.example.systempractice;

import java.io.IOException;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

public class MainController {
    private final AccountService accounts = new AccountService(database_server::getConnection);
    private boolean busy;
    @FXML private Label formTitle;
    @FXML private Label formHint;
    @FXML private VBox loginPane;
    @FXML private VBox signupPane;
    @FXML private TextField loginEmailField;
    @FXML private PasswordField loginPasswordField;
    @FXML private Button loginButton;
    @FXML private Label loginMessageLabel;
    @FXML private TextField signupEmailField;
    @FXML private TextField signupUsernameField;
    @FXML private PasswordField signupPasswordField;
    @FXML private PasswordField signupConfirmPasswordField;
    @FXML private Button signupButton;
    @FXML private Label signupMessageLabel;

    @FXML private void initialize() {
        Ui.limit(loginEmailField, 254);
        Ui.limit(loginPasswordField, 256);
        Ui.limit(signupEmailField, 254);
        Ui.limit(signupUsernameField, 100);
        Ui.limit(signupPasswordField, 256);
        Ui.limit(signupConfirmPasswordField, 256);
        // Enter moves to the next field; Enter in the last field submits (set in the FXML).
        loginEmailField.setOnAction(e -> loginPasswordField.requestFocus());
        signupEmailField.setOnAction(e -> signupUsernameField.requestFocus());
        signupUsernameField.setOnAction(e -> signupPasswordField.requestFocus());
        signupPasswordField.setOnAction(e -> signupConfirmPasswordField.requestFocus());
        showLoginForm();
        Platform.runLater(loginEmailField::requestFocus);
    }

    @FXML private void onLoginButtonClick() {
        if (busy) return;
        String email = loginEmailField.getText().trim();
        String password = loginPasswordField.getText();
        if (email.isEmpty() || password.isEmpty()) {
            Ui.message(loginMessageLabel, "Enter your email and password.", Ui.Kind.ERROR);
            return;
        }
        Ui.hide(loginMessageLabel);
        setBusy(true);
        Async.run(() -> accounts.authenticate(email, password), role -> {
            if (role.isEmpty()) {
                setBusy(false);
                loginPasswordField.clear();
                loginPasswordField.requestFocus();
                Ui.message(loginMessageLabel, "Incorrect email or password.", Ui.Kind.ERROR);
                return;
            }
            openDashboard(AccountService.normalizeEmail(email), role.get());
        }, error -> {
            setBusy(false);
            Ui.message(loginMessageLabel, DbErrors.describe(error, "log in"), Ui.Kind.ERROR);
        });
    }

    private void openDashboard(String email, AccountService.Role role) {
        try {
            Stage stage = (Stage) loginPane.getScene().getWindow();
            loginPasswordField.clear();
            if (role == AccountService.Role.MANAGER) {
                ManagerController controller = Ui.show(stage, "manager.fxml");
                Ui.ensureSize(stage, 1100, 780);
                controller.setEmail(email);
            } else {
                TenantController controller = Ui.show(stage, "tenant.fxml");
                controller.setEmail(email);
            }
        } catch (IOException e) {
            setBusy(false);
            Ui.message(loginMessageLabel, "Unable to open your dashboard.", Ui.Kind.ERROR);
        }
    }

    @FXML private void onShowSignup() {
        if (busy) return;
        Ui.hide(loginMessageLabel);
        showSignupForm();
        signupEmailField.requestFocus();
    }

    @FXML private void onBackToLoginClick() {
        if (busy) return;
        showLoginForm();
        loginEmailField.requestFocus();
    }

    @FXML private void onSignupButtonClick() {
        if (busy) return;
        String email = signupEmailField.getText();
        String username = signupUsernameField.getText();
        String password = signupPasswordField.getText();
        if (!password.equals(signupConfirmPasswordField.getText())) {
            Ui.message(signupMessageLabel, "Passwords do not match.", Ui.Kind.ERROR);
            return;
        }
        Ui.hide(signupMessageLabel);
        setBusy(true);
        Async.run(() -> accounts.signup(email, username, password), result -> {
            setBusy(false);
            switch (result) {
                case INVALID_EMAIL -> Ui.message(signupMessageLabel, "Enter a valid email address.", Ui.Kind.ERROR);
                case INVALID_USERNAME -> Ui.message(signupMessageLabel, "Enter a username of 1 to 100 characters.", Ui.Kind.ERROR);
                case INVALID_PASSWORD -> Ui.message(signupMessageLabel, "Password must be 8 to 256 characters.", Ui.Kind.ERROR);
                case USERNAME_TAKEN -> Ui.message(signupMessageLabel, "That username is already taken.", Ui.Kind.ERROR);
                case EMAIL_TAKEN -> Ui.message(signupMessageLabel, "That email is already registered.", Ui.Kind.ERROR);
                case CREATED -> {
                    String registered = AccountService.normalizeEmail(email);
                    signupEmailField.clear();
                    signupUsernameField.clear();
                    signupPasswordField.clear();
                    signupConfirmPasswordField.clear();
                    showLoginForm();
                    loginEmailField.setText(registered);
                    loginPasswordField.clear();
                    Ui.message(loginMessageLabel, "Account created. Log in to continue.", Ui.Kind.SUCCESS);
                    loginPasswordField.requestFocus();
                }
            }
        }, error -> {
            setBusy(false);
            Ui.message(signupMessageLabel, DbErrors.describe(error, "create the account"), Ui.Kind.ERROR);
        });
    }

    private void showLoginForm() {
        formTitle.setText("Log in");
        formHint.setText("Welcome back. Enter your details to continue.");
        Ui.hide(signupMessageLabel);
        setPane(signupPane, false);
        setPane(loginPane, true);
    }

    private void showSignupForm() {
        formTitle.setText("Create your account");
        formHint.setText("Use the email your landlord has on record.");
        Ui.hide(loginMessageLabel);
        setPane(loginPane, false);
        setPane(signupPane, true);
    }

    private static void setPane(VBox pane, boolean shown) {
        pane.setVisible(shown);
        pane.setManaged(shown);
    }

    private void setBusy(boolean value) {
        busy = value;
        loginPane.setDisable(value);
        signupPane.setDisable(value);
        loginButton.setText(value ? "Signing in..." : "Log in");
        signupButton.setText(value ? "Creating account..." : "Create account");
    }
}
