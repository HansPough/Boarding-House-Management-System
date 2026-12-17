package com.example.systempractice;

import java.io.IOException;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.function.Function;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.stage.Stage;

public class ManagerController {
    @FunctionalInterface private interface SqlAction { void run() throws SQLException; }

    private ManagerService service;
    private String email;
    private final BooleanProperty busy = new SimpleBooleanProperty(false);
    private final ObservableList<ManagerService.RequestRow> requests = FXCollections.observableArrayList();
    private final FilteredList<ManagerService.RequestRow> visibleRequests = new FilteredList<>(requests);

    @FXML private Label captionLabel;
    @FXML private Label welcomeLabel;
    @FXML private Button refreshButton;
    @FXML private Button logoutButton;
    @FXML private Label tenantCountLabel;
    @FXML private Label roomCountLabel;
    @FXML private Label openRequestCountLabel;
    @FXML private Label collectedLabel;
    @FXML private Label messageLabel;
    @FXML private TabPane tabs;
    // maintenance requests
    @FXML private ComboBox<String> requestFilter;
    @FXML private TableView<ManagerService.RequestRow> requestTable;
    @FXML private Label requestDetailLabel;
    @FXML private ComboBox<String> statusChoice;
    @FXML private Button applyStatusButton;
    // tenants
    @FXML private TableView<ManagerService.TenantRow> tenantTable;
    @FXML private ComboBox<ManagerService.RoomRow> roomChoice;
    @FXML private Button assignButton;
    @FXML private Button unassignButton;
    // rooms
    @FXML private TableView<ManagerService.RoomRow> roomTable;
    @FXML private TextField roomNumberField;
    @FXML private TextField roomRentField;
    @FXML private TextField roomDescriptionField;
    @FXML private Button addRoomButton;
    @FXML private Button saveRoomButton;
    @FXML private Button deleteRoomButton;
    @FXML private Button newRoomButton;
    // payments
    @FXML private ComboBox<ManagerService.TenantRow> tenantChoice;
    @FXML private TextField paymentAmountField;
    @FXML private DatePicker paymentDatePicker;
    @FXML private TextField paymentNoteField;
    @FXML private Button recordPaymentButton;
    @FXML private TableView<ManagerService.PaymentRow> paymentTable;
    @FXML private Button deletePaymentButton;

    @FXML private void initialize() {
        buildRequestTable();
        buildTenantTable();
        buildRoomTable();
        buildPaymentTable();

        requestFilter.getItems().setAll("All", "Open", "In Progress", "Resolved", "Closed");
        requestFilter.setValue("All");
        requestFilter.valueProperty().addListener((obs, old, value) ->
                visibleRequests.setPredicate(r -> value == null || value.equals("All") || value.equals(r.status())));
        statusChoice.getItems().setAll(ManagerService.STATUSES);
        roomChoice.setConverter(Ui.labels(r -> "Room " + r.number() + "  (" + Formats.money(r.monthlyRent()) + ")"));
        tenantChoice.setConverter(Ui.labels(ManagerService.TenantRow::email));
        paymentDatePicker.setValue(LocalDate.now());

        Ui.limit(roomNumberField, 50);
        Ui.limit(roomRentField, 14);
        Ui.limit(roomDescriptionField, 500);
        Ui.limit(paymentAmountField, 14);
        Ui.limit(paymentNoteField, 500);

        // selecting a request shows it in full and preselects its status
        requestTable.getSelectionModel().selectedItemProperty().addListener((obs, old, r) -> {
            requestDetailLabel.setText(r == null ? "Select a request to read it in full."
                    : r.email() + (r.roomNumber() == null ? "" : "  \u00b7  Room " + r.roomNumber()) + ":  " + r.description());
            if (r != null) statusChoice.setValue(r.status());
        });
        // selecting a room fills the edit form
        roomTable.getSelectionModel().selectedItemProperty().addListener((obs, old, r) -> {
            if (r == null) return;
            roomNumberField.setText(r.number());
            roomRentField.setText(r.monthlyRent().toPlainString());
            roomDescriptionField.setText(r.description() == null ? "" : r.description());
        });

        var requestSel = requestTable.getSelectionModel().selectedItemProperty();
        var tenantSel = tenantTable.getSelectionModel().selectedItemProperty();
        var roomSel = roomTable.getSelectionModel().selectedItemProperty();
        var paymentSel = paymentTable.getSelectionModel().selectedItemProperty();
        refreshButton.disableProperty().bind(busy);
        applyStatusButton.disableProperty().bind(requestSel.isNull().or(statusChoice.valueProperty().isNull()).or(busy));
        assignButton.disableProperty().bind(tenantSel.isNull().or(roomChoice.valueProperty().isNull()).or(busy));
        unassignButton.disableProperty().bind(Bindings.createBooleanBinding(
                () -> tenantSel.get() == null || tenantSel.get().roomNumber() == null, tenantSel).or(busy));
        addRoomButton.disableProperty().bind(busy);
        saveRoomButton.disableProperty().bind(roomSel.isNull().or(busy));
        deleteRoomButton.disableProperty().bind(roomSel.isNull().or(busy));
        recordPaymentButton.disableProperty().bind(busy);
        deletePaymentButton.disableProperty().bind(paymentSel.isNull().or(busy));
    }

    public void setEmail(String email) {
        this.email = AccountService.normalizeEmail(email);
        this.service = new ManagerService(database_server::getConnection, this.email);
        welcomeLabel.setText("Welcome, " + this.email);
        refresh();
    }

    // ---------- loading ----------

    @FXML private void refresh() {
        if (service == null || busy.get()) return;
        busy.set(true);
        Async.run(service::overview, overview -> {
            busy.set(false);
            Ui.hide(messageLabel);
            render(overview);
        }, error -> {
            busy.set(false);
            Ui.message(messageLabel, DbErrors.describe(error, "load the dashboard"), Ui.Kind.ERROR);
        });
    }

    /** Runs a change, then reloads everything. A failed reload must not look like a failed change. */
    private void act(SqlAction action, String success, Runnable onSuccess) {
        if (busy.get()) return;
        busy.set(true);
        Async.run(() -> {
            action.run();
            try { return service.overview(); } catch (SQLException e) { return null; }
        }, overview -> {
            busy.set(false);
            if (onSuccess != null) onSuccess.run();
            if (overview == null) {
                Ui.message(messageLabel, success + " The lists could not be refreshed. Press Refresh.", Ui.Kind.INFO);
            } else {
                render(overview);
                Ui.message(messageLabel, success, Ui.Kind.SUCCESS);
            }
        }, error -> {
            busy.set(false);
            Ui.message(messageLabel, DbErrors.describe(error, "save the change"), Ui.Kind.ERROR);
        });
    }

    private void render(ManagerService.Overview data) {
        String tenantKey = tenantChoice.getValue() == null ? null : tenantChoice.getValue().email();
        Long roomKey = roomChoice.getValue() == null ? null : roomChoice.getValue().id();

        replace(requestTable, requests, data.requests(), ManagerService.RequestRow::id);
        replace(tenantTable, tenantTable.getItems(), data.tenants(), ManagerService.TenantRow::email);
        replace(roomTable, roomTable.getItems(), data.rooms(), ManagerService.RoomRow::id);
        replace(paymentTable, paymentTable.getItems(), data.payments(), ManagerService.PaymentRow::id);
        roomChoice.getItems().setAll(data.rooms());
        tenantChoice.getItems().setAll(data.tenants());
        roomChoice.setValue(data.rooms().stream().filter(r -> Long.valueOf(r.id()).equals(roomKey)).findFirst().orElse(null));
        tenantChoice.setValue(data.tenants().stream().filter(t -> t.email().equals(tenantKey)).findFirst().orElse(null));

        long occupied = data.rooms().stream().filter(r -> r.occupants() > 0).count();
        tenantCountLabel.setText(String.valueOf(data.tenants().size()));
        roomCountLabel.setText(occupied + " / " + data.rooms().size());
        openRequestCountLabel.setText(String.valueOf(data.requests().stream().filter(r -> "Open".equals(r.status())).count()));
        collectedLabel.setText(Formats.money(data.collectedThisMonth()));
        captionLabel.setText("Manager dashboard  \u00b7  updated "
                + DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(LocalTime.now()));
    }

    /** Swaps the rows but keeps the same row selected (matched by key) so work isn't interrupted. */
    private static <T> void replace(TableView<T> table, List<T> target, List<T> items, Function<T, Object> key) {
        T selected = table.getSelectionModel().getSelectedItem();
        Object selectedKey = selected == null ? null : key.apply(selected);
        target.clear();
        target.addAll(items);
        if (selectedKey != null) {
            for (T item : table.getItems()) {
                if (key.apply(item).equals(selectedKey)) { table.getSelectionModel().select(item); return; }
            }
        }
        table.getSelectionModel().clearSelection();
    }

    // ---------- maintenance requests ----------

    @FXML private void onApplyStatus() {
        var request = requestTable.getSelectionModel().getSelectedItem();
        String status = statusChoice.getValue();
        if (request == null || status == null) return;
        act(() -> service.setRequestStatus(request.id(), status), "Request marked " + status + ".", null);
    }

    // ---------- tenants ----------

    @FXML private void onAssignRoom() {
        var tenant = tenantTable.getSelectionModel().getSelectedItem();
        var room = roomChoice.getValue();
        if (tenant == null || room == null) return;
        act(() -> service.assignRoom(tenant.email(), room.id()), tenant.email() + " is now in room " + room.number() + ".", null);
    }

    @FXML private void onUnassignRoom() {
        var tenant = tenantTable.getSelectionModel().getSelectedItem();
        if (tenant == null) return;
        act(() -> service.unassignRoom(tenant.email()), tenant.email() + " was removed from their room.", null);
    }

    // ---------- rooms ----------

    @FXML private void onAddRoom() {
        BigDecimal rent;
        try { rent = Formats.parseAmount(roomRentField.getText()); }
        catch (IllegalArgumentException e) { Ui.message(messageLabel, "Monthly rent: " + e.getMessage(), Ui.Kind.ERROR); return; }
        String number = roomNumberField.getText();
        String description = roomDescriptionField.getText();
        act(() -> service.addRoom(number, description, rent), "Room " + number.trim() + " added.", this::clearRoomForm);
    }

    @FXML private void onSaveRoom() {
        var room = roomTable.getSelectionModel().getSelectedItem();
        if (room == null) return;
        BigDecimal rent;
        try { rent = Formats.parseAmount(roomRentField.getText()); }
        catch (IllegalArgumentException e) { Ui.message(messageLabel, "Monthly rent: " + e.getMessage(), Ui.Kind.ERROR); return; }
        String number = roomNumberField.getText();
        String description = roomDescriptionField.getText();
        act(() -> service.updateRoom(room.id(), number, description, rent), "Room " + number.trim() + " updated.", null);
    }

    @FXML private void onDeleteRoom() {
        var room = roomTable.getSelectionModel().getSelectedItem();
        if (room == null) return;
        if (!Ui.confirm(roomTable.getScene().getWindow(), "Delete room " + room.number() + "? This cannot be undone.", "Delete room")) return;
        act(() -> service.deleteRoom(room.id()), "Room " + room.number() + " deleted.", this::clearRoomForm);
    }

    @FXML private void onNewRoom() { clearRoomForm(); }

    private void clearRoomForm() {
        roomTable.getSelectionModel().clearSelection();
        roomNumberField.clear();
        roomRentField.clear();
        roomDescriptionField.clear();
    }

    // ---------- payments ----------

    @FXML private void onRecordPayment() {
        var tenant = tenantChoice.getValue();
        if (tenant == null) { Ui.message(messageLabel, "Choose a tenant.", Ui.Kind.ERROR); return; }
        BigDecimal amount;
        try { amount = Formats.parseAmount(paymentAmountField.getText()); }
        catch (IllegalArgumentException e) { Ui.message(messageLabel, "Amount: " + e.getMessage(), Ui.Kind.ERROR); return; }
        LocalDate date = paymentDatePicker.getValue();
        String note = paymentNoteField.getText();
        BigDecimal paid = amount;
        act(() -> service.recordPayment(tenant.email(), paid, date, note),
                "Recorded " + Formats.money(paid) + " from " + tenant.email() + ".", () -> {
                    paymentAmountField.clear();
                    paymentNoteField.clear();
                });
    }

    @FXML private void onDeletePayment() {
        var payment = paymentTable.getSelectionModel().getSelectedItem();
        if (payment == null) return;
        String what = Formats.money(payment.amount()) + " from " + payment.email() + " on " + Formats.date(payment.paidOn());
        if (!Ui.confirm(paymentTable.getScene().getWindow(), "Delete the payment record of " + what + "? This cannot be undone.", "Delete payment")) return;
        act(() -> service.deletePayment(payment.id()), "Payment record deleted.", null);
    }

    // ---------- navigation ----------

    @FXML private void onLogout() {
        try {
            Stage stage = (Stage) welcomeLabel.getScene().getWindow();
            Ui.show(stage, "login_page.fxml");
        } catch (IOException e) {
            Ui.message(messageLabel, "Unable to return to the login page.", Ui.Kind.ERROR);
        }
    }

    // ---------- table setup ----------

    private void buildRequestTable() {
        TableColumn<ManagerService.RequestRow, String> status = fixed(column("Status", 120, ManagerService.RequestRow::status), 120);
        status.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(null);
                if (empty || item == null) { setGraphic(null); return; }
                Label badge = new Label(item);
                badge.getStyleClass().addAll("badge", Ui.badgeClass(item));
                setGraphic(badge);
            }
        });
        requestTable.getColumns().setAll(List.of(
                status,
                fixed(column("Date", 120, r -> Formats.date(r.createdAt().toLocalDate())), 120),
                fixed(column("Tenant", 230, ManagerService.RequestRow::email), 230),
                fixed(column("Room", 80, r -> r.roomNumber() == null ? "-" : r.roomNumber()), 80),
                column("Request", 420, r -> r.description().replace('\n', ' '))));
        requestTable.setItems(visibleRequests);
        requestTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        requestTable.setPlaceholder(new Label("No maintenance requests."));
    }

    private void buildTenantTable() {
        tenantTable.getColumns().setAll(List.of(
                column("Email", 300, ManagerService.TenantRow::email),
                column("Username", 200, ManagerService.TenantRow::username),
                fixed(column("Room", 160, t -> t.roomNumber() == null ? "Not assigned" : t.roomNumber()), 160)));
        tenantTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        tenantTable.setPlaceholder(new Label("No tenants have registered yet."));
    }

    private void buildRoomTable() {
        TableColumn<ManagerService.RoomRow, String> rent = fixed(numeric(column("Monthly rent", 150, r -> Formats.money(r.monthlyRent()))), 150);
        roomTable.getColumns().setAll(List.of(
                fixed(column("Room", 100, ManagerService.RoomRow::number), 100),
                rent,
                fixed(column("Tenants", 90, r -> String.valueOf(r.occupants())), 90),
                column("Description", 420, r -> r.description() == null ? "" : r.description())));
        roomTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        roomTable.setPlaceholder(new Label("No rooms yet. Add one below."));
    }

    private void buildPaymentTable() {
        TableColumn<ManagerService.PaymentRow, String> amount = fixed(numeric(column("Amount", 150, r -> Formats.money(r.amount()))), 150);
        paymentTable.getColumns().setAll(List.of(
                fixed(column("Date", 130, r -> Formats.date(r.paidOn())), 130),
                column("Tenant", 260, ManagerService.PaymentRow::email),
                amount,
                column("Note", 340, r -> r.note() == null ? "" : r.note())));
        paymentTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        paymentTable.setPlaceholder(new Label("No payments recorded yet."));
    }

    /** Keeps a short column at a set width so the wide text column gets the spare room. */
    private static <T> TableColumn<T, String> fixed(TableColumn<T, String> column, double width) {
        column.setMinWidth(width);
        column.setPrefWidth(width);
        column.setMaxWidth(width);
        return column;
    }

    private static <T> TableColumn<T, String> numeric(TableColumn<T, String> column) {
        column.setStyle("-fx-alignment: CENTER-RIGHT;");
        column.getStyleClass().add("numeric-column");
        return column;
    }

    private static <T> TableColumn<T, String> column(String title, double width, Function<T, String> value) {
        TableColumn<T, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        column.setPrefWidth(width);
        return column;
    }
}
