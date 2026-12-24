package com.example.systempractice;

import java.util.function.Consumer;
import javafx.event.ActionEvent;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/** "Change password" for someone who is already signed in. Stays open and explains problems until it works. */
final class PasswordDialog {
    private PasswordDialog() { }

    static void open(Window owner, String email, Consumer<String> onChanged) {
        AccountService accounts = new AccountService(database_server::getConnection);
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Change password");
        ButtonType save = new ButtonType("Save password", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);
        dialog.getDialogPane().getStylesheets().add(Ui.class.getResource("styles.css").toExternalForm());
        dialog.getDialogPane().getStyleClass().add("root");
        dialog.getDialogPane().setPrefWidth(420);

        PasswordField current = new PasswordField();
        PasswordField next = new PasswordField();
        PasswordField confirm = new PasswordField();
        current.setPromptText("Your current password");
        next.setPromptText("At least 8 characters");
        confirm.setPromptText("Type the new password again");
        for (PasswordField f : new PasswordField[] { current, next, confirm }) Ui.limit(f, 256);
        Label message = new Label();
        message.setWrapText(true);
        Ui.hide(message);
        VBox box = new VBox(8, field("Current password", current), field("New password", next), field("Confirm new password", confirm), message);
        box.setStyle("-fx-padding: 8 0 0 0;");
        dialog.getDialogPane().setContent(box);

        Button saveButton = (Button) dialog.getDialogPane().lookupButton(save);
        saveButton.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume(); // stay open until it works
            if (!next.getText().equals(confirm.getText())) { Ui.message(message, "The new passwords do not match.", Ui.Kind.ERROR); return; }
            Ui.hide(message);
            saveButton.setDisable(true);
            String old = current.getText(), fresh = next.getText();
            Async.run(() -> accounts.changePassword(email, old, fresh), result -> {
                saveButton.setDisable(false);
                switch (result) {
                    case CHANGED -> { dialog.close(); onChanged.accept("Your password was changed."); }
                    case WRONG_CURRENT -> Ui.message(message, "The current password is not right.", Ui.Kind.ERROR);
                    case INVALID_NEW -> Ui.message(message, "The new password must be 8 to 256 characters.", Ui.Kind.ERROR);
                    case SAME_AS_OLD -> Ui.message(message, "Choose a password different from the current one.", Ui.Kind.ERROR);
                }
            }, error -> {
                saveButton.setDisable(false);
                Ui.message(message, DbErrors.describe(error, "change the password"), Ui.Kind.ERROR);
            });
        });
        dialog.show();
        current.requestFocus();
    }

    private static VBox field(String label, PasswordField field) {
        Label l = new Label(label);
        l.getStyleClass().add("field-label");
        return new VBox(4, l, field);
    }
}
