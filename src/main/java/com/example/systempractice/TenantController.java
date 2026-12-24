package com.example.systempractice;

import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.concurrent.Callable;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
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
    private final ObservableList<TenantService.RoomOption> roomOptions = FXCollections.observableArrayList();
    private final FilteredList<TenantService.RoomOption> visibleRoomOptions = new FilteredList<>(roomOptions);
    @FXML private Label captionLabel;
    @FXML private Label welcomeLabel;
    @FXML private Button refreshButton;
    @FXML private Button logoutButton;
    @FXML private Label pageMessageLabel;
    @FXML private HBox roomDetails;
    @FXML private Label roomNumberLabel;
    @FXML private Label roomTypeLabel;
    @FXML private Label roomRentCaption;
    @FXML private Label roomRentLabel;
    @FXML private Label roomDescriptionLabel;
    @FXML private Label roomEmptyLabel;
    @FXML private VBox roomChoiceCard;
    @FXML private ComboBox<String> typeFilter;
    @FXML private ComboBox<String> kindFilter;
    @FXML private TableView<TenantService.RoomOption> availableRoomTable;
    @FXML private Label roomChoiceHint;
    @FXML private Button chooseRoomButton;
    @FXML private Label roomMessageLabel;
    @FXML private HBox rentSummaryBox;
    @FXML private Label balanceLabel;
    @FXML private Label balanceHintLabel;
    @FXML private ComboBox<String> priorityChoice;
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
        buildRoomChoice();
        priorityChoice.getItems().setAll(ManagerService.PRIORITIES);
        priorityChoice.setValue("Normal");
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
        String priority = priorityChoice.getValue() == null ? "Normal" : priorityChoice.getValue();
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
            service.submitRequest(email, description, priority);
            try { return service.dashboard(email); } catch (java.sql.SQLException e) { return null; }
        };
        Async.run(work, dashboard -> {
            setBusy(false);
            requestDescription.clear();
            priorityChoice.setValue("Normal");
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
            roomRentCaption.setText(room.capacity() > 1 ? "RENT PER PERSON" : "MONTHLY RENT");
            roomTypeLabel.setText(room.roomType() + "  \u00b7  " + room.kind());
            String description = room.description();
            roomDescriptionLabel.setText(description == null || description.isBlank() ? "-" : description);
            roomDetails.setVisible(true);
            roomDetails.setManaged(true);
            roomEmptyLabel.setVisible(false);
            roomEmptyLabel.setManaged(false);
            showCard(false);
        }, () -> {
            roomDetails.setVisible(false);
            roomDetails.setManaged(false);
            roomEmptyLabel.setText(data.availableRooms().isEmpty()
                    ? "You do not have a room yet, and no rooms have free space right now. Ask your landlord."
                    : "You do not have a room yet. Choose one below, or ask your landlord to assign one.");
            roomOptions.setAll(data.availableRooms());
            showCard(!data.availableRooms().isEmpty());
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

        renderRent(data.rent());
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

    /** Shows what is owed. Hidden until the tenant has a room (or has ever been charged). */
    private void renderRent(TenantService.RentSummary rent) {
        boolean show = rent.movedInOn() != null || rent.due().signum() > 0 || rent.credit().signum() > 0;
        rentSummaryBox.setVisible(show);
        rentSummaryBox.setManaged(show);
        balanceLabel.setText(Formats.money(rent.due()));
        balanceHintLabel.getStyleClass().removeAll("badge", "badge-overdue", "badge-open", "badge-resolved", "badge-credit", "body-text");
        if (rent.overdue().signum() > 0) {
            balanceHintLabel.setText(Formats.money(rent.overdue()) + " is overdue. Rent is due on the 1st and counts as late after the 5th. Please pay your manager as soon as you can.");
            balanceHintLabel.getStyleClass().add("badge-overdue");
        } else if (rent.due().signum() > 0) {
            balanceHintLabel.setText("Rent is due on the 1st of each month. It counts as late after the 5th.");
            balanceHintLabel.getStyleClass().add("badge-open");
        } else if (rent.credit().signum() > 0) {
            balanceHintLabel.setText("You are paid ahead by " + Formats.money(rent.credit()) + ".");
            balanceHintLabel.getStyleClass().add("badge-credit");
        } else {
            balanceHintLabel.setText("You are all paid up.");
            balanceHintLabel.getStyleClass().add("badge-resolved");
        }
        balanceHintLabel.getStyleClass().add("badge");
    }

    @FXML private void onChangePassword() {
        PasswordDialog.open(welcomeLabel.getScene().getWindow(), email, text -> Ui.message(pageMessageLabel, text, Ui.Kind.SUCCESS));
    }

    private Node requestRow(TenantService.Request request) {
        Label badge = new Label(request.status());
        badge.getStyleClass().addAll("badge", Ui.badgeClass(request.status()));
        Label date = new Label(Formats.date(request.createdAt().toLocalDate()));
        date.getStyleClass().add("row-date");
        HBox header = new HBox(10, badge);
        if ("Urgent".equals(request.priority()) || "Low".equals(request.priority())) {
            Label priority = new Label(request.priority());
            priority.getStyleClass().addAll("badge", "Urgent".equals(request.priority()) ? "badge-urgent" : "badge-low");
            header.getChildren().add(priority);
        }
        header.getChildren().add(date);
        header.setAlignment(Pos.CENTER_LEFT);
        Label description = new Label(request.description());
        description.getStyleClass().add("body-text");
        description.setWrapText(true);
        description.setMaxWidth(Double.MAX_VALUE);
        VBox row = new VBox(6, header, description);
        if (request.staffNote() != null && !request.staffNote().isBlank()) {
            Label note = new Label("Note from staff: " + request.staffNote());
            note.getStyleClass().add("staff-note");
            note.setWrapText(true);
            note.setMaxWidth(Double.MAX_VALUE);
            row.getChildren().add(note);
        }
        row.getStyleClass().add("row");
        return row;
    }


    // ---------- choosing a room ----------

    private void buildRoomChoice() {
        typeFilter.getItems().setAll("Any", "Standard", "Premium");
        typeFilter.setValue("Any");
        kindFilter.getItems().setAll("Any", "Private", "Shared");
        kindFilter.setValue("Any");
        typeFilter.valueProperty().addListener((obs, old, v) -> applyRoomFilter());
        kindFilter.valueProperty().addListener((obs, old, v) -> applyRoomFilter());

        TableColumn<TenantService.RoomOption, String> rent = roomColumn("Rent / month", 175, r -> Formats.rentShort(r.monthlyRent(), r.capacity()));
        rent.setStyle("-fx-alignment: CENTER-RIGHT;");
        rent.getStyleClass().add("numeric-column");
        availableRoomTable.getColumns().setAll(List.of(
                narrow(roomColumn("Room", 70, TenantService.RoomOption::number), 70),
                narrow(roomColumn("Type", 90, TenantService.RoomOption::roomType), 90),
                narrow(roomColumn("Kind", 80, TenantService.RoomOption::kind), 80),
                narrow(roomColumn("Free spaces", 105, r -> r.freeSpaces() + " of " + r.capacity()), 105),
                narrow(rent, 175),
                roomColumn("Details", 300, r -> r.description() == null ? "" : r.description())));
        availableRoomTable.setItems(visibleRoomOptions);
        availableRoomTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        availableRoomTable.setPlaceholder(new Label("No rooms match. Try different options."));
        availableRoomTable.getSelectionModel().selectedItemProperty().addListener((obs, old, r) -> {
            roomChoiceHint.setText(r == null ? "Select a room to continue."
                    : "Room " + r.number() + ": " + r.roomType() + ", " + r.kind().toLowerCase() + ", " + Formats.rent(r.monthlyRent(), r.capacity()) + " per month.");
            updateChooseButton();
        });
        updateChooseButton();
    }

    /** Keeps a short column at a set width so the Details column gets the spare room. */
    private static TableColumn<TenantService.RoomOption, String> narrow(TableColumn<TenantService.RoomOption, String> column, double width) {
        column.setMinWidth(width);
        column.setMaxWidth(width);
        return column;
    }

    private static TableColumn<TenantService.RoomOption, String> roomColumn(String title, double width, java.util.function.Function<TenantService.RoomOption, String> value) {
        TableColumn<TenantService.RoomOption, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        column.setPrefWidth(width);
        return column;
    }

    private void applyRoomFilter() {
        String type = typeFilter.getValue() == null ? "Any" : typeFilter.getValue();
        String kind = kindFilter.getValue() == null ? "Any" : kindFilter.getValue();
        visibleRoomOptions.setPredicate(r -> (type.equals("Any") || type.equals(r.roomType())) && (kind.equals("Any") || kind.equals(r.kind())));
    }

    private void showCard(boolean visible) {
        roomChoiceCard.setVisible(visible);
        roomChoiceCard.setManaged(visible);
    }

    private void updateChooseButton() {
        chooseRoomButton.setDisable(busy || availableRoomTable.getSelectionModel().getSelectedItem() == null);
    }

    @FXML private void chooseRoom() {
        if (busy) return;
        var room = availableRoomTable.getSelectionModel().getSelectedItem();
        if (room == null || email == null || email.isBlank()) return;
        String what = "Room " + room.number() + " (" + room.roomType() + ", " + room.kind().toLowerCase() + ", " + Formats.rent(room.monthlyRent(), room.capacity()) + " per month)";
        if (!Ui.confirm(chooseRoomButton.getScene().getWindow(),
                "Choose " + what + "? After this, only your manager can change your room.", "Choose room")) return;
        Ui.hide(roomMessageLabel);
        setBusy(true);
        // As with requests: a failed reload after a successful choice must not look like a failed choice.
        Callable<TenantService.Dashboard> work = () -> {
            service.selectRoom(email, room.id());
            try { return service.dashboard(email); } catch (java.sql.SQLException e) { return null; }
        };
        Async.run(work, dashboard -> {
            setBusy(false);
            if (dashboard == null) {
                Ui.message(pageMessageLabel, "Room " + room.number() + " is yours, but the page could not be refreshed. Press Refresh.", Ui.Kind.INFO);
            } else {
                render(dashboard);
                Ui.message(pageMessageLabel, "You are now in room " + room.number() + ".", Ui.Kind.SUCCESS);
            }
        }, error -> {
            setBusy(false);
            Ui.message(roomMessageLabel, DbErrors.describe(error, "choose the room"), Ui.Kind.ERROR);
            refresh(); // the list may be out of date, for example if someone else took the last space
        });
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
        updateChooseButton();
    }
}
