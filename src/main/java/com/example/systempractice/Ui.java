package com.example.systempractice;

import java.io.IOException;
import java.util.List;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TextFormatter;
import javafx.scene.control.TextInputControl;
import javafx.geometry.Rectangle2D;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.StringConverter;
import java.util.function.Function;

/** Small helpers shared by the screens: navigation, inline messages and input limits. */
final class Ui {
    static final double WIDTH = 820;
    static final double HEIGHT = 740;

    enum Kind {
        ERROR("message-error"), SUCCESS("message-success"), INFO("message-info");
        final String styleClass;
        Kind(String styleClass) { this.styleClass = styleClass; }
    }

    private Ui() { }

    /**
     * Shows an FXML screen on the stage and returns its controller. The existing scene's root is
     * swapped, so the window keeps whatever size the person gave it.
     */
    static <C> C show(Stage stage, String fxml) throws IOException {
        FXMLLoader loader = new FXMLLoader(Ui.class.getResource(fxml));
        Parent root = loader.load();
        Scene scene = stage.getScene();
        if (scene == null) {
            scene = new Scene(root, WIDTH, HEIGHT);
            scene.getStylesheets().add(Ui.class.getResource("styles.css").toExternalForm());
            stage.setScene(scene);
        } else {
            scene.setRoot(root);
        }
        return loader.getController();
    }

    static void message(Label label, String text, Kind kind) {
        List<String> classes = label.getStyleClass();
        classes.removeAll(List.of(Kind.ERROR.styleClass, Kind.SUCCESS.styleClass, Kind.INFO.styleClass));
        if (!classes.contains("message")) classes.add("message");
        classes.add(kind.styleClass);
        label.setText(text);
        label.setVisible(true);
        label.setManaged(true);
    }

    static void hide(Label label) {
        label.setText("");
        label.setVisible(false);
        label.setManaged(false);
    }

    /** Stops typing beyond the length the database column allows. */
    static void limit(TextInputControl field, int max) {
        field.setTextFormatter(new TextFormatter<String>(change -> change.getControlNewText().length() <= max ? change : null));
    }

    /** Grows the window to at least the given size (never beyond the screen), for the wider manager screen. */
    static void ensureSize(Stage stage, double width, double height) {
        if (stage.isMaximized() || stage.isFullScreen()) return;
        Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
        double w = Math.min(Math.max(stage.getWidth(), width), bounds.getWidth());
        double h = Math.min(Math.max(stage.getHeight(), height), bounds.getHeight());
        if (w != stage.getWidth() || h != stage.getHeight()) {
            stage.setWidth(w);
            stage.setHeight(h);
            stage.centerOnScreen();
        }
    }

    /** Asks for confirmation before something that cannot be undone. */
    static boolean confirm(Window owner, String message, String confirmLabel) {
        ButtonType yes = new ButtonType(confirmLabel, ButtonBar.ButtonData.OK_DONE);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, yes, ButtonType.CANCEL);
        alert.initOwner(owner);
        alert.setTitle("Please confirm");
        alert.setHeaderText(null);
        alert.getDialogPane().getStylesheets().add(Ui.class.getResource("styles.css").toExternalForm());
        alert.getDialogPane().getStyleClass().add("root");
        // Without these the message is cut off with "..." on some platforms.
        alert.getDialogPane().setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        alert.getDialogPane().setPrefWidth(480);
        return alert.showAndWait().filter(b -> b == yes).isPresent();
    }

    static <T> StringConverter<T> labels(Function<T, String> label) {
        return new StringConverter<>() {
            @Override public String toString(T value) { return value == null ? "" : label.apply(value); }
            @Override public T fromString(String text) { return null; }
        };
    }

    static String badgeClass(String status) {
        if (status == null) return "badge-closed";
        return switch (status) {
            case "Open" -> "badge-open";
            case "In Progress" -> "badge-progress";
            case "Resolved" -> "badge-resolved";
            default -> "badge-closed";
        };
    }

    /** Asks where to save, then writes the text as UTF-8 (with a byte-order mark so Excel reads the peso sign and names). */
    static void saveText(Window owner, String suggestedName, String content, Label messageLabel) {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Save as");
        chooser.setInitialFileName(suggestedName);
        chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("CSV files", "*.csv"));
        java.io.File file = chooser.showSaveDialog(owner);
        if (file == null) return;
        try {
            java.nio.file.Files.writeString(file.toPath(), "\uFEFF" + content, java.nio.charset.StandardCharsets.UTF_8);
            message(messageLabel, "Saved " + file.getName() + ".", Kind.SUCCESS);
        } catch (IOException e) {
            message(messageLabel, "Could not save the file: " + (e.getMessage() == null ? "unknown error" : e.getMessage()), Kind.ERROR);
        }
    }

    /** Shows a temporary password once, in a box it can be copied from. */
    static void showTemporaryPassword(Window owner, String email, String password) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, null, ButtonType.OK);
        alert.initOwner(owner);
        alert.setTitle("Temporary password");
        alert.setHeaderText(null);
        Label text = new Label("Temporary password for " + email + ". It is shown only now. They must choose their own password the first time they log in.");
        text.setWrapText(true);
        javafx.scene.control.TextField field = new javafx.scene.control.TextField(password);
        field.setEditable(false);
        field.setStyle("-fx-font-family: monospace; -fx-font-size: 18px;");
        alert.getDialogPane().setContent(new javafx.scene.layout.VBox(10, text, field));
        alert.getDialogPane().getStylesheets().add(Ui.class.getResource("styles.css").toExternalForm());
        alert.getDialogPane().getStyleClass().add("root");
        alert.getDialogPane().setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        alert.getDialogPane().setPrefWidth(480);
        alert.showAndWait();
    }
}
