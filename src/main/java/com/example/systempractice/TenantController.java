package com.example.systempractice;

import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.concurrent.Callable;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

public class TenantController {
    private static final int MAX_REQUEST_LENGTH = 1000;
    private final TenantService service = new TenantService(database_server::getConnection);
    private String email;
    private boolean busy;
    @FXML private Label captionLabel;
    @FXML private Label welcomeLabel;
    @FXML private Button refreshButton;
    @FXML private Button logoutButton;
    @FXML private Label pageMessageLabel;
    @FXML private HBox roomDetails;
    @FXML private Label roomNumberLabel;
    @FXML private Label roomRentLabel;
    @FXML private Label roomDescriptionLabel;
    @FXML private Label roomEmptyLabel;
    @FXML private Label paymentCountLabel;
    @FXML private VBox paymentRows;
    @FXML private Label paymentEmptyLabel;
    @FXML private Label requestCountLabel;
    @FXML private VBox requestRows;
    @FXML private Label requestEmptyLabel;
    @FXML private TextArea requestDescription;
    @FXML private Label requestCounterLabel;
    @FXML private Button submitButton;
    @FXML private Label requestMessageLabel;

    @FXML private void initialize() {
        Ui.limit(requestDescription, MAX_REQUEST_LENGTH);
        requestDescription.textProperty().addListener((obs, old, text) ->
                requestCounterLabel.setText(text.length() + " / " + MAX_REQUEST_LENGTH));
    }

    public void setEmail(String email) {
        this.email = AccountService.normalizeEmail(email);
        welcomeLabel.setText("Welcome, " + this.email);
        refresh();
    }

    @FXML private void refresh() {
        if (email == null || email.isBlank()) {
            Ui.message(pageMessageLabel, "No account is logged in.", Ui.Kind.ERROR);
            return;
        }
        if (busy) return;
        setBusy(true);
        Async.run(() -> service.dashboard(email), dashboard -> {
            setBusy(false);
            Ui.hide(pageMessageLabel);
            render(dashboard);
        }, error -> {
            setBusy(false);
            Ui.message(pageMessageLabel, DbErrors.describe(error, "load your details"), Ui.Kind.ERROR);
            if (roomEmptyLabel.getText().equals("Loading...")) roomEmptyLabel.setText("Room details unavailable.");
        });
    }

    @FXML private void submitRequest() {
        if (busy) return;
        if (email == null || email.isBlank()) {
            Ui.message(requestMessageLabel, "No account is logged in.", Ui.Kind.ERROR);
            return;
        }
        String description = requestDescription.getText();
        if (description == null || description.isBlank()) {
            Ui.message(requestMessageLabel, "Describe the issue before submitting.", Ui.Kind.ERROR);
            requestDescription.requestFocus();
            return;
        }
        Ui.hide(requestMessageLabel);
        setBusy(true);
        // A failed reload after a successful insert must not look like a failed submit, or the
        // tenant would resubmit and create a duplicate. The task returns null in that case.
        Callable<TenantService.Dashboard> work = () -> {
            service.submitRequest(email, description);
            try { return service.dashboard(email); } catch (java.sql.SQLException e) { return null; }
        };
        Async.run(work, dashboard -> {
            setBusy(false);
            requestDescription.clear();
            if (dashboard == null) {
                Ui.message(requestMessageLabel, "Request submitted, but the list could not be refreshed. Press Refresh.", Ui.Kind.INFO);
            } else {
                render(dashboard);
                Ui.message(requestMessageLabel, "Maintenance request submitted.", Ui.Kind.SUCCESS);
            }
        }, error -> {
            setBusy(false);
            Ui.message(requestMessageLabel, DbErrors.describe(error, "submit the request"), Ui.Kind.ERROR);
        });
    }

    @FXML private void onLogout() {
        try {
            Stage stage = (Stage) welcomeLabel.getScene().getWindow();
            Ui.show(stage, "login_page.fxml");
        } catch (IOException e) {
            Ui.message(pageMessageLabel, "Unable to return to the login page.", Ui.Kind.ERROR);
        }
    }

    private void render(TenantService.Dashboard data) {
        data.room().ifPresentOrElse(room -> {
            roomNumberLabel.setText(room.number());
            roomRentLabel.setText(Formats.money(room.monthlyRent()));
            String description = room.description();
            roomDescriptionLabel.setText(description == null || description.isBlank() ? "-" : description);
            roomDetails.setVisible(true);
            roomDetails.setManaged(true);
            roomEmptyLabel.setVisible(false);
            roomEmptyLabel.setManaged(false);
        }, () -> {
            roomDetails.setVisible(false);
            roomDetails.setManaged(false);
            roomEmptyLabel.setText("No room has been assigned to your account yet. Ask your landlord to assign one.");
            roomEmptyLabel.setVisible(true);
            roomEmptyLabel.setManaged(true);
        });

        List<TenantService.Payment> payments = data.payments();
        paymentRows.getChildren().setAll(payments.stream().map(this::paymentRow).toList());
        markLast(paymentRows);
        paymentCountLabel.setText(payments.isEmpty() ? "" : payments.size() + (payments.size() == 1 ? " record" : " records"));
        show(paymentEmptyLabel, payments.isEmpty());

        List<TenantService.Request> requests = data.requests();
        requestRows.getChildren().setAll(requests.stream().map(this::requestRow).toList());
        markLast(requestRows);
        requestCountLabel.setText(requests.isEmpty() ? "" : requests.size() + (requests.size() == 1 ? " request" : " requests"));
        show(requestEmptyLabel, requests.isEmpty());

        captionLabel.setText("Tenant dashboard  \u00b7  updated "
                + DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(LocalTime.now()));
    }

    private Node paymentRow(TenantService.Payment payment) {
        VBox text = new VBox(2);
        Label date = new Label(Formats.date(payment.paidOn()));
        date.getStyleClass().add("row-title");
        text.getChildren().add(date);
        if (payment.note() != null && !payment.note().isBlank()) {
            Label note = new Label(payment.note());
            note.getStyleClass().add("row-note");
            note.setWrapText(true);
            text.getChildren().add(note);
        }
        Label amount = new Label(Formats.money(payment.amount()));
        amount.getStyleClass().add("row-amount");
        amount.setMinWidth(Region.USE_PREF_SIZE); // never let a long note squeeze the amount into "..."
        HBox.setHgrow(text, Priority.ALWAYS);
        text.setMinWidth(0);
        HBox row = new HBox(12, text, amount);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("row");
        return row;
    }

    private Node requestRow(TenantService.Request request) {
        Label badge = new Label(request.status());
        badge.getStyleClass().addAll("badge", Ui.badgeClass(request.status()));
        Label date = new Label(Formats.date(request.createdAt().toLocalDate()));
        date.getStyleClass().add("row-date");
        HBox header = new HBox(10, badge, date);
        header.setAlignment(Pos.CENTER_LEFT);
        Label description = new Label(request.description());
        description.getStyleClass().add("body-text");
        description.setWrapText(true);
        description.setMaxWidth(Double.MAX_VALUE);
        VBox row = new VBox(6, header, description);
        row.getStyleClass().add("row");
        return row;
    }

    private static void markLast(VBox rows) {
        if (!rows.getChildren().isEmpty()) {
            rows.getChildren().get(rows.getChildren().size() - 1).getStyleClass().add("row-last");
        }
    }

    private static void show(Label label, boolean visible) {
        label.setVisible(visible);
        label.setManaged(visible);
    }

    private void setBusy(boolean value) {
        busy = value;
        refreshButton.setDisable(value);
        submitButton.setDisable(value);
        refreshButton.setText(value ? "Loading..." : "Refresh");
    }
}
