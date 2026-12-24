package com.example.systempractice;

import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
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
    // kept in memory only between a login with a temporary password and choosing a new one
    private String pendingEmail;
    private String pendingPassword;
    private AccountService.Role pendingRole;
    @FXML private Label formTitle;
    @FXML private Label formHint;
    @FXML private VBox loginPane;
    @FXML private VBox signupPane;
    @FXML private VBox changePane;
    @FXML private PasswordField newPasswordField;
    @FXML private PasswordField confirmNewPasswordField;
    @FXML private Button changePasswordButton;
    @FXML private Label changeMessageLabel;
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
        Ui.limit(newPasswordField, 256);
        Ui.limit(confirmNewPasswordField, 256);
        newPasswordField.setOnAction(e -> confirmNewPasswordField.requestFocus());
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
        Async.run(() -> accounts.attempt(email, password), result -> {
            switch (result.status()) {
                case OK -> {
                    if (result.mustChangePassword()) {
                        pendingEmail = AccountService.normalizeEmail(email);
                        pendingPassword = password;
                        pendingRole = result.role();
                        setBusy(false);
                        showChangeForm();
                        return;
                    }
                    openDashboard(AccountService.normalizeEmail(email), result.role());
                }
                case LOCKED -> {
                    setBusy(false);
                    loginPasswordField.clear();
                    String until = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(result.lockedUntil());
                    Ui.message(loginMessageLabel, "Too many wrong passwords. This account is locked until " + until + ".", Ui.Kind.ERROR);
                }
                case DISABLED -> {
                    setBusy(false);
                    loginPasswordField.clear();
                    Ui.message(loginMessageLabel, "This account has been turned off. Ask an administrator.", Ui.Kind.ERROR);
                }
                default -> {
                    setBusy(false);
                    loginPasswordField.clear();
                    loginPasswordField.requestFocus();
                    Ui.message(loginMessageLabel, "Incorrect email or password.", Ui.Kind.ERROR);
                }
            }
        }, error -> {
            setBusy(false);
            Ui.message(loginMessageLabel, DbErrors.describe(error, "log in"), Ui.Kind.ERROR);
        });
    }

    @FXML private void onChangePasswordClick() {
        if (busy || pendingEmail == null) return;
        String fresh = newPasswordField.getText();
        if (!fresh.equals(confirmNewPasswordField.getText())) {
            Ui.message(changeMessageLabel, "The two passwords do not match.", Ui.Kind.ERROR);
            return;
        }
        Ui.hide(changeMessageLabel);
        setBusy(true);
        String email = pendingEmail, temporary = pendingPassword;
        Async.run(() -> accounts.changePassword(email, temporary, fresh), result -> {
            switch (result) {
                case CHANGED -> {
                    AccountService.Role role = pendingRole;
                    clearPending();
                    openDashboard(email, role);
                }
                case INVALID_NEW -> { setBusy(false); Ui.message(changeMessageLabel, "The password must be 8 to 256 characters.", Ui.Kind.ERROR); }
                case SAME_AS_OLD -> { setBusy(false); Ui.message(changeMessageLabel, "Choose a password different from the temporary one.", Ui.Kind.ERROR); }
                case WRONG_CURRENT -> {
                    setBusy(false);
                    clearPending();
                    showLoginForm();
                    Ui.message(loginMessageLabel, "That temporary password is no longer valid. Log in again.", Ui.Kind.ERROR);
                }
            }
        }, error -> {
            setBusy(false);
            Ui.message(changeMessageLabel, DbErrors.describe(error, "change the password"), Ui.Kind.ERROR);
        });
    }

    @FXML private void onCancelChangeClick() {
        if (busy) return;
        clearPending();
        showLoginForm();
        loginEmailField.requestFocus();
    }

    private void clearPending() {
        pendingEmail = null;
        pendingPassword = null;
        pendingRole = null;
        newPasswordField.clear();
        confirmNewPasswordField.clear();
        Ui.hide(changeMessageLabel);
    }

    private void openDashboard(String email, AccountService.Role role) {
        try {
            Stage stage = (Stage) loginPane.getScene().getWindow();
            loginPasswordField.clear();
            if (role.isStaff()) {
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
        setPane(changePane, false);
        setPane(loginPane, true);
    }

    private void showChangeForm() {
        formTitle.setText("Choose a new password");
        formHint.setText("You signed in with a temporary password. Choose your own to continue.");
        Ui.hide(loginMessageLabel);
        setPane(loginPane, false);
        setPane(signupPane, false);
        setPane(changePane, true);
        newPasswordField.requestFocus();
    }

    private void showSignupForm() {
        formTitle.setText("Create your account");
        formHint.setText("Use the email your landlord has on record.");
        Ui.hide(loginMessageLabel);
        setPane(loginPane, false);
        setPane(changePane, false);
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
        changePane.setDisable(value);
        changePasswordButton.setText(value ? "Saving..." : "Save and continue");
        loginButton.setText(value ? "Signing in..." : "Log in");
        signupButton.setText(value ? "Creating account..." : "Create account");
    }
}
