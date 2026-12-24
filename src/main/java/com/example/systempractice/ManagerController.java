package com.example.systempractice;

import java.io.IOException;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/** The dashboard for staff, managers and administrators. Tabs and totals appear only for what the account may do. */
public class ManagerController {
    @FunctionalInterface private interface SqlAction { void run() throws SQLException; }

    private ManagerService service;
    private String email;
    private Access appliedAccess;
    private String lastPrefill = "";
    private final BooleanProperty busy = new SimpleBooleanProperty(false);
    private final ObservableList<ManagerService.RequestRow> requests = FXCollections.observableArrayList();
    private final FilteredList<ManagerService.RequestRow> visibleRequests = new FilteredList<>(requests);
    private final ObservableList<ManagerService.TenantRow> tenants = FXCollections.observableArrayList();
    private final FilteredList<ManagerService.TenantRow> visibleTenants = new FilteredList<>(tenants);
    private final ObservableList<ManagerService.PaymentRow> payments = FXCollections.observableArrayList();
    private final FilteredList<ManagerService.PaymentRow> visiblePayments = new FilteredList<>(payments);
    private final ObservableList<ManagerService.HistoryRow> history = FXCollections.observableArrayList();
    private final FilteredList<ManagerService.HistoryRow> visibleHistory = new FilteredList<>(history);
    private TableColumn<ManagerService.TenantRow, String> dueColumn;
    private TableColumn<ManagerService.TenantRow, String> overdueColumn;
    private final ObservableList<ManagerService.AccountRow> accounts = FXCollections.observableArrayList();
    private final FilteredList<ManagerService.AccountRow> visibleAccounts = new FilteredList<>(accounts);

    @FXML private Label captionLabel;
    @FXML private Label welcomeLabel;
    @FXML private Button refreshButton;
    @FXML private Button logoutButton;
    @FXML private VBox statTenants;
    @FXML private VBox statRooms;
    @FXML private VBox statRequests;
    @FXML private VBox statCollected;
    @FXML private Label tenantCountLabel;
    @FXML private Label roomCountLabel;
    @FXML private Label openRequestCountLabel;
    @FXML private Label collectedLabel;
    @FXML private Label collectedHintLabel;
    @FXML private VBox statOverdue;
    @FXML private Label overdueLabel;
    @FXML private Label overdueHintLabel;
    @FXML private Label messageLabel;
    @FXML private TabPane tabs;
    @FXML private Tab requestsTab;
    @FXML private Tab tenantsTab;
    @FXML private Tab roomsTab;
    @FXML private Tab paymentsTab;
    @FXML private Tab historyTab;
    @FXML private Tab accountsTab;
    // maintenance requests
    @FXML private ComboBox<String> requestFilter;
    @FXML private TableView<ManagerService.RequestRow> requestTable;
    @FXML private Label requestDetailLabel;
    @FXML private ComboBox<String> statusChoice;
    @FXML private TextField requestNoteField;
    @FXML private Button applyStatusButton;
    // tenants
    @FXML private TableView<ManagerService.TenantRow> tenantTable;
    @FXML private ComboBox<ManagerService.RoomRow> roomChoice;
    @FXML private Button assignButton;
    @FXML private Button unassignButton;
    @FXML private TextField tenantSearch;
    @FXML private Button exportTenantsButton;
    @FXML private DatePicker moveInPicker;
    @FXML private Button saveMoveInButton;
    // rooms
    @FXML private TableView<ManagerService.RoomRow> roomTable;
    @FXML private TextField roomNumberField;
    @FXML private ComboBox<String> roomTypeChoice;
    @FXML private TextField roomCapacityField;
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
    @FXML private Label paymentHintLabel;
    @FXML private TextField paymentSearch;
    @FXML private Button exportPaymentsButton;
    @FXML private TableView<ManagerService.PaymentRow> paymentTable;
    @FXML private Button deletePaymentButton;
    // history
    @FXML private TextField historySearch;
    @FXML private TableView<ManagerService.HistoryRow> historyTable;
    // accounts
    @FXML private ComboBox<String> accountFilter;
    @FXML private TableView<ManagerService.AccountRow> accountTable;
    @FXML private TextField accountEmailField;
    @FXML private TextField accountUsernameField;
    @FXML private PasswordField accountPasswordField;
    @FXML private ComboBox<String> accountRoleChoice;
    @FXML private CheckBox permRooms;
    @FXML private CheckBox permTenants;
    @FXML private CheckBox permPayments;
    @FXML private CheckBox permRequests;
    @FXML private CheckBox permHistory;
    @FXML private Button createAccountButton;
    @FXML private Button saveAccessButton;
    @FXML private Button resetPasswordButton;
    @FXML private Button toggleActiveButton;
    @FXML private Button clearAccountButton;

    @FXML private void initialize() {
        buildRequestTable();
        buildTenantTable();
        buildRoomTable();
        buildPaymentTable();
        buildHistoryTable();
        buildAccountTable();

        requestFilter.getItems().setAll("All", "Open", "In Progress", "Resolved", "Closed");
        requestFilter.setValue("All");
        requestFilter.valueProperty().addListener((obs, old, value) ->
                visibleRequests.setPredicate(r -> value == null || value.equals("All") || value.equals(r.status())));
        statusChoice.getItems().setAll(ManagerService.STATUSES);
        roomChoice.setConverter(Ui.labels(r -> "Room " + r.number() + "  \u00b7  " + r.roomType() + "  \u00b7  " + r.kind()
                + "  \u00b7  " + r.occupants() + "/" + r.capacity() + "  \u00b7  " + Formats.rentShort(r.monthlyRent(), r.capacity())));
        tenantChoice.setConverter(Ui.labels(ManagerService.TenantRow::email));
        paymentDatePicker.setValue(LocalDate.now());
        // choosing a tenant fills in that tenant's own rent (the room's rent: per room if private, per person if shared)
        tenantChoice.valueProperty().addListener((obs, old, tenant) -> {
            String current = paymentAmountField.getText() == null ? "" : paymentAmountField.getText();
            if (!current.isBlank() && !current.equals(lastPrefill)) return; // never overwrite what the person typed
            lastPrefill = tenant == null || tenant.monthlyRent() == null ? "" : tenant.monthlyRent().toPlainString();
            paymentAmountField.setText(lastPrefill);
        });
        roomTypeChoice.getItems().setAll(ManagerService.ROOM_TYPES);
        roomTypeChoice.setValue("Standard");
        roomCapacityField.setText("1");
        accountFilter.getItems().setAll("All", "Tenants", "Staff", "Managers", "Admins");
        accountFilter.setValue("All");
        accountFilter.valueProperty().addListener((obs, old, value) -> visibleAccounts.setPredicate(a -> switch (value == null ? "All" : value) {
            case "Tenants" -> a.role() == AccountService.Role.TENANT;
            case "Staff" -> a.role() == AccountService.Role.STAFF;
            case "Managers" -> a.role() == AccountService.Role.MANAGER;
            case "Admins" -> a.role() == AccountService.Role.ADMIN;
            default -> true;
        }));
        accountRoleChoice.getItems().setAll("Tenant", "Staff", "Manager");
        accountRoleChoice.setValue("Staff");
        for (CheckBox box : permissionBoxes()) box.disableProperty().bind(accountRoleChoice.valueProperty().isNotEqualTo("Staff"));

        bindSearch(tenantSearch, visibleTenants, t -> t.email() + " " + t.username() + " " + nz(t.roomNumber()));
        bindSearch(paymentSearch, visiblePayments, p -> p.email() + " " + nz(p.note()) + " " + p.paidOn() + " " + Formats.money(p.amount()));
        bindSearch(historySearch, visibleHistory, h -> h.actor() + " " + h.action() + " " + h.details());
        Ui.limit(requestNoteField, 500);
        Ui.limit(roomNumberField, 50);
        Ui.limit(roomCapacityField, 2);
        Ui.limit(roomRentField, 14);
        Ui.limit(roomDescriptionField, 500);
        Ui.limit(paymentAmountField, 14);
        Ui.limit(paymentNoteField, 500);
        Ui.limit(accountEmailField, 254);
        Ui.limit(accountUsernameField, 100);
        Ui.limit(accountPasswordField, 256);

        // selecting a request shows it in full and preselects its status
        requestTable.getSelectionModel().selectedItemProperty().addListener((obs, old, r) -> {
            requestNoteField.setText(r == null || r.staffNote() == null ? "" : r.staffNote());
            requestDetailLabel.setText(r == null ? "Select a request to read it in full."
                    : r.email() + (r.roomNumber() == null ? "" : "  \u00b7  Room " + r.roomNumber()) + ":  " + r.description());
            if (r != null) statusChoice.setValue(r.status());
        });
        tenantTable.getSelectionModel().selectedItemProperty().addListener((obs, old, t) -> moveInPicker.setValue(t == null ? null : t.movedInOn()));
        tenantChoice.valueProperty().addListener((obs, old, t) -> {
            if (t == null || !(appliedAccess != null && appliedAccess.has(Permission.PAYMENTS))) { paymentHintLabel.setText(""); return; }
            paymentHintLabel.setText(t.overdue().signum() > 0 ? t.email() + " owes " + Formats.money(t.due()) + ", of which " + Formats.money(t.overdue()) + " is overdue."
                    : t.due().signum() > 0 ? t.email() + " owes " + Formats.money(t.due()) + " (not overdue yet)." : t.email() + " has nothing due.");
        });
        // selecting a room fills the edit form
        roomTable.getSelectionModel().selectedItemProperty().addListener((obs, old, r) -> {
            if (r == null) return;
            roomNumberField.setText(r.number());
            roomTypeChoice.setValue(r.roomType());
            roomCapacityField.setText(String.valueOf(r.capacity()));
            roomRentField.setText(r.monthlyRent().toPlainString());
            roomDescriptionField.setText(r.description() == null ? "" : r.description());
        });
        // selecting an account fills the access form
        accountTable.getSelectionModel().selectedItemProperty().addListener((obs, old, a) -> {
            if (a == null) return;
            accountEmailField.setText(a.email());
            accountUsernameField.setText(a.username());
            accountPasswordField.clear();
            accountRoleChoice.setValue(a.role() == AccountService.Role.TENANT ? "Tenant" : a.role() == AccountService.Role.STAFF ? "Staff" : "Manager");
            Set<Permission> granted = a.role() == AccountService.Role.STAFF ? Permission.parse(a.permissions()) : EnumSet.noneOf(Permission.class);
            permRooms.setSelected(granted.contains(Permission.ROOMS));
            permTenants.setSelected(granted.contains(Permission.TENANTS));
            permPayments.setSelected(granted.contains(Permission.PAYMENTS));
            permRequests.setSelected(granted.contains(Permission.REQUESTS));
            permHistory.setSelected(granted.contains(Permission.HISTORY));
        });

        var requestSel = requestTable.getSelectionModel().selectedItemProperty();
        var tenantSel = tenantTable.getSelectionModel().selectedItemProperty();
        var roomSel = roomTable.getSelectionModel().selectedItemProperty();
        var paymentSel = paymentTable.getSelectionModel().selectedItemProperty();
        var accountSel = accountTable.getSelectionModel().selectedItemProperty();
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
        createAccountButton.disableProperty().bind(busy);
        // admins are never changed here, and nobody can change their own access
        var accountLocked = Bindings.createBooleanBinding(
                () -> accountSel.get() == null || accountSel.get().role() == AccountService.Role.ADMIN
                        || accountSel.get().email().equals(email), accountSel);
        saveAccessButton.disableProperty().bind(accountLocked.or(busy));
        resetPasswordButton.disableProperty().bind(accountLocked.or(busy));
        toggleActiveButton.disableProperty().bind(accountLocked.or(busy));
        accountSel.addListener((obs, old, a) -> toggleActiveButton.setText(a != null && !a.active() ? "Turn on" : "Turn off"));
        saveMoveInButton.disableProperty().bind(Bindings.createBooleanBinding(
                () -> tenantSel.get() == null || tenantSel.get().roomNumber() == null, tenantSel).or(moveInPicker.valueProperty().isNull()).or(busy));
    }

    private List<CheckBox> permissionBoxes() { return List.of(permRooms, permTenants, permPayments, permRequests, permHistory); }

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
            if (overview == null) {
                Ui.message(messageLabel, success + " The lists could not be refreshed. Press Refresh.", Ui.Kind.INFO);
            } else {
                render(overview);
                Ui.message(messageLabel, success, Ui.Kind.SUCCESS);
            }
            // After the lists refresh, so clearing a form is not undone by the refresh (for example the prefilled amount).
            if (onSuccess != null) onSuccess.run();
        }, error -> {
            busy.set(false);
            Ui.message(messageLabel, DbErrors.describe(error, "save the change"), Ui.Kind.ERROR);
        });
    }

    private void render(ManagerService.Overview data) {
        applyAccess(data.access());
        String tenantKey = tenantChoice.getValue() == null ? null : tenantChoice.getValue().email();
        Long roomKey = roomChoice.getValue() == null ? null : roomChoice.getValue().id();

        replace(requestTable, requests, data.requests(), ManagerService.RequestRow::id);
        replace(tenantTable, tenants, data.tenants(), ManagerService.TenantRow::email);
        replace(roomTable, roomTable.getItems(), data.rooms(), ManagerService.RoomRow::id);
        replace(paymentTable, payments, data.payments(), ManagerService.PaymentRow::id);
        replace(historyTable, history, data.history(), ManagerService.HistoryRow::id);
        replace(accountTable, accounts, data.accounts(), ManagerService.AccountRow::email);
        List<ManagerService.RoomRow> withSpace = data.rooms().stream().filter(r -> r.freeSpaces() > 0).toList();
        roomChoice.getItems().setAll(withSpace);
        tenantChoice.getItems().setAll(data.tenants());
        roomChoice.setValue(withSpace.stream().filter(r -> Long.valueOf(r.id()).equals(roomKey)).findFirst().orElse(null));
        var sameTenant = data.tenants().stream().filter(t -> t.email().equals(tenantKey)).findFirst().orElse(null);
        if (sameTenant != null && tenantChoice.getValue() != null && sameTenant.email().equals(tenantChoice.getValue().email())) {
            tenantChoice.getSelectionModel().select(sameTenant); // same person: keep the amount already typed
        } else {
            tenantChoice.setValue(sameTenant);
        }

        int taken = data.rooms().stream().mapToInt(ManagerService.RoomRow::occupants).sum();
        int spaces = data.rooms().stream().mapToInt(ManagerService.RoomRow::capacity).sum();
        tenantCountLabel.setText(String.valueOf(data.tenants().size()));
        roomCountLabel.setText(taken + " / " + spaces);
        openRequestCountLabel.setText(String.valueOf(data.requests().stream().filter(r -> "Open".equals(r.status())).count()));
        collectedLabel.setText(Formats.money(data.collectedThisMonth()));
        collectedHintLabel.setText("of " + Formats.money(data.expectedMonthly()) + " expected");
        BigDecimal overdue = data.tenants().stream().map(ManagerService.TenantRow::overdue).reduce(BigDecimal.ZERO, BigDecimal::add);
        long late = data.tenants().stream().filter(t -> t.overdue().signum() > 0).count();
        overdueLabel.setText(Formats.money(overdue));
        overdueHintLabel.setText(late == 0 ? "nobody is late" : late + (late == 1 ? " tenant is late" : " tenants are late"));
        overdueLabel.getStyleClass().remove("cell-overdue");
        if (overdue.signum() > 0) overdueLabel.getStyleClass().add("cell-overdue");
        captionLabel.setText(dashboardName(data.access()) + "  \u00b7  updated "
                + DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(LocalTime.now()));
    }

    private static String dashboardName(Access access) {
        return switch (access.role()) {
            case ADMIN -> "Admin dashboard";
            case MANAGER -> "Manager dashboard";
            default -> "Staff dashboard";
        };
    }

    /** Shows only the tabs and totals this account may use. */
    private void applyAccess(Access access) {
        if (access.equals(appliedAccess)) return;
        appliedAccess = access;
        List<Tab> allowed = new java.util.ArrayList<>();
        if (access.has(Permission.REQUESTS)) allowed.add(requestsTab);
        if (access.has(Permission.TENANTS)) allowed.add(tenantsTab);
        if (access.has(Permission.ROOMS)) allowed.add(roomsTab);
        if (access.has(Permission.PAYMENTS)) allowed.add(paymentsTab);
        if (access.has(Permission.HISTORY)) allowed.add(historyTab);
        if (access.isAdmin()) allowed.add(accountsTab);
        tabs.getTabs().setAll(allowed);
        show(statTenants, access.has(Permission.TENANTS));
        show(statRooms, access.has(Permission.ROOMS) || access.has(Permission.TENANTS));
        show(statRequests, access.has(Permission.REQUESTS));
        show(statCollected, access.has(Permission.PAYMENTS));
        show(statOverdue, access.has(Permission.PAYMENTS));
        dueColumn.setVisible(access.has(Permission.PAYMENTS));
        overdueColumn.setVisible(access.has(Permission.PAYMENTS));
        exportTenantsButton.setVisible(access.has(Permission.PAYMENTS));
        exportTenantsButton.setManaged(access.has(Permission.PAYMENTS));
        if (allowed.isEmpty()) {
            Ui.message(messageLabel, "Your account has no permissions yet. Ask an administrator to give you access.", Ui.Kind.INFO);
        }
    }

    private static void show(VBox box, boolean visible) {
        box.setVisible(visible);
        box.setManaged(visible);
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
        String note = requestNoteField.getText();
        act(() -> service.updateRequest(request.id(), status, note), "Request marked " + status + (note == null || note.isBlank() ? "." : ", with your note for the tenant."), null);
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
        int capacity;
        try { rent = Formats.parseAmount(roomRentField.getText()); }
        catch (IllegalArgumentException e) { Ui.message(messageLabel, "Monthly rent: " + e.getMessage(), Ui.Kind.ERROR); return; }
        try { capacity = parseCapacity(roomCapacityField.getText()); }
        catch (IllegalArgumentException e) { Ui.message(messageLabel, e.getMessage(), Ui.Kind.ERROR); return; }
        String number = roomNumberField.getText();
        String description = roomDescriptionField.getText();
        String type = roomTypeChoice.getValue();
        act(() -> service.addRoom(number, description, rent, type, capacity), "Room " + number.trim() + " added.", this::clearRoomForm);
    }

    @FXML private void onSaveRoom() {
        var room = roomTable.getSelectionModel().getSelectedItem();
        if (room == null) return;
        BigDecimal rent;
        int capacity;
        try { rent = Formats.parseAmount(roomRentField.getText()); }
        catch (IllegalArgumentException e) { Ui.message(messageLabel, "Monthly rent: " + e.getMessage(), Ui.Kind.ERROR); return; }
        try { capacity = parseCapacity(roomCapacityField.getText()); }
        catch (IllegalArgumentException e) { Ui.message(messageLabel, e.getMessage(), Ui.Kind.ERROR); return; }
        String number = roomNumberField.getText();
        String description = roomDescriptionField.getText();
        String type = roomTypeChoice.getValue();
        act(() -> service.updateRoom(room.id(), number, description, rent, type, capacity), "Room " + number.trim() + " updated.", null);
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
        roomTypeChoice.setValue("Standard");
        roomCapacityField.setText("1");
        roomRentField.clear();
        roomDescriptionField.clear();
    }

    static int parseCapacity(String text) {
        String message = "Capacity must be a whole number from 1 to " + ManagerService.MAX_CAPACITY + ".";
        try {
            int value = Integer.parseInt(text == null ? "" : text.trim());
            if (value < 1 || value > ManagerService.MAX_CAPACITY) throw new IllegalArgumentException(message);
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(message);
        }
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
                    lastPrefill = "";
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

    // ---------- accounts (administrators) ----------

    private AccountService.Role chosenRole() {
        return switch (accountRoleChoice.getValue() == null ? "" : accountRoleChoice.getValue()) {
            case "Staff" -> AccountService.Role.STAFF;
            case "Manager" -> AccountService.Role.MANAGER;
            default -> AccountService.Role.TENANT;
        };
    }

    private Set<Permission> chosenPermissions() {
        Set<Permission> set = EnumSet.noneOf(Permission.class);
        if (permRooms.isSelected()) set.add(Permission.ROOMS);
        if (permTenants.isSelected()) set.add(Permission.TENANTS);
        if (permPayments.isSelected()) set.add(Permission.PAYMENTS);
        if (permRequests.isSelected()) set.add(Permission.REQUESTS);
        if (permHistory.isSelected()) set.add(Permission.HISTORY);
        return set;
    }

    @FXML private void onCreateAccount() {
        String newEmail = accountEmailField.getText();
        String username = accountUsernameField.getText();
        String password = accountPasswordField.getText();
        AccountService.Role role = chosenRole();
        Set<Permission> permissions = chosenPermissions();
        act(() -> service.createStaffAccount(newEmail, username, password, role, permissions),
                "Account created for " + AccountService.normalizeEmail(newEmail) + ". Ask them to change the temporary password.", this::clearAccountForm);
    }

    @FXML private void onSaveAccess() {
        var account = accountTable.getSelectionModel().getSelectedItem();
        if (account == null) return;
        AccountService.Role role = chosenRole();
        Set<Permission> permissions = chosenPermissions();
        act(() -> service.setAccountAccess(account.email(), role, permissions), "Access updated for " + account.email() + ".", null);
    }

    @FXML private void onClearAccount() { clearAccountForm(); }

    private void clearAccountForm() {
        accountTable.getSelectionModel().clearSelection();
        accountEmailField.clear();
        accountUsernameField.clear();
        accountPasswordField.clear();
        accountRoleChoice.setValue("Staff");
        for (CheckBox box : permissionBoxes()) box.setSelected(false);
    }

    @FXML private void onSaveMoveIn() {
        var tenant = tenantTable.getSelectionModel().getSelectedItem();
        LocalDate date = moveInPicker.getValue();
        if (tenant == null || date == null) return;
        act(() -> service.setMoveInDate(tenant.email(), date), tenant.email() + " moved in on " + Formats.date(date) + ".", null);
    }

    @FXML private void onExportTenants() {
        Ui.saveText(tenantTable.getScene().getWindow(), "tenant-balances-" + LocalDate.now() + ".csv", Csv.balances(List.copyOf(tenants)), messageLabel);
    }

    @FXML private void onExportPayments() {
        Ui.saveText(paymentTable.getScene().getWindow(), "payments-" + LocalDate.now() + ".csv", Csv.payments(List.copyOf(payments)), messageLabel);
    }

    @FXML private void onResetPassword() {
        var account = accountTable.getSelectionModel().getSelectedItem();
        if (account == null || busy.get()) return;
        if (!Ui.confirm(accountTable.getScene().getWindow(), "Reset the password for " + account.email() + "? Their current password stops working and they must choose a new one.", "Reset password")) return;
        busy.set(true);
        Async.run(() -> {
            String temporary = service.resetPassword(account.email());
            ManagerService.Overview overview = null;
            try { overview = service.overview(); } catch (SQLException ignored) { }
            return new Object[] { temporary, overview };
        }, result -> {
            busy.set(false);
            if (result[1] != null) render((ManagerService.Overview) result[1]);
            Ui.message(messageLabel, "Password reset for " + account.email() + ".", Ui.Kind.SUCCESS);
            Ui.showTemporaryPassword(accountTable.getScene().getWindow(), account.email(), (String) result[0]);
        }, error -> {
            busy.set(false);
            Ui.message(messageLabel, DbErrors.describe(error, "reset the password"), Ui.Kind.ERROR);
        });
    }

    @FXML private void onToggleActive() {
        var account = accountTable.getSelectionModel().getSelectedItem();
        if (account == null) return;
        boolean turnOn = !account.active();
        if (!turnOn && !Ui.confirm(accountTable.getScene().getWindow(),
                "Turn off " + account.email() + "? They will not be able to log in or do anything until you turn them back on. Nothing is deleted.", "Turn off")) return;
        act(() -> service.setAccountActive(account.email(), turnOn), account.email() + (turnOn ? " was turned on." : " was turned off."), null);
    }

    @FXML private void onChangePassword() {
        PasswordDialog.open(welcomeLabel.getScene().getWindow(), email, text -> Ui.message(messageLabel, text, Ui.Kind.SUCCESS));
    }

    private static String nz(String text) { return text == null ? "" : text; }

    private static <T> void bindSearch(TextField field, FilteredList<T> list, Function<T, String> text) {
        field.textProperty().addListener((obs, old, query) -> {
            String q = query == null ? "" : query.trim().toLowerCase();
            list.setPredicate(item -> q.isEmpty() || text.apply(item).toLowerCase().contains(q));
        });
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
        TableColumn<ManagerService.RequestRow, String> priority = fixed(column("Priority", 90, ManagerService.RequestRow::priority), 90);
        priority.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(null);
                if (empty || item == null || "Normal".equals(item)) { setGraphic(null); setText(empty || item == null ? null : item); return; }
                Label badge = new Label(item);
                badge.getStyleClass().addAll("badge", "Urgent".equals(item) ? "badge-urgent" : "badge-low");
                setGraphic(badge);
            }
        });
        requestTable.getColumns().setAll(List.of(
                status,
                priority,
                fixed(column("Date", 120, r -> Formats.date(r.createdAt().toLocalDate())), 120),
                fixed(column("Tenant", 230, ManagerService.RequestRow::email), 230),
                fixed(column("Room", 80, r -> r.roomNumber() == null ? "-" : r.roomNumber()), 80),
                column("Request", 420, r -> r.description().replace('\n', ' '))));
        requestTable.setItems(visibleRequests);
        requestTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        requestTable.setPlaceholder(new Label("No maintenance requests."));
    }

    private void buildTenantTable() {
        TableColumn<ManagerService.TenantRow, String> due = fixed(numeric(column("Balance due", 130, r -> Formats.money(r.due()))), 130);
        TableColumn<ManagerService.TenantRow, String> late = fixed(numeric(column("Overdue", 120, r -> Formats.money(r.overdue()))), 120);
        late.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                getStyleClass().remove("cell-overdue");
                if (!empty && getTableRow() != null && getTableRow().getItem() != null && getTableRow().getItem().overdue().signum() > 0) getStyleClass().add("cell-overdue");
            }
        });
        dueColumn = due;
        overdueColumn = late;
        tenantTable.getColumns().setAll(List.of(
                column("Email", 260, ManagerService.TenantRow::email),
                fixed(column("Username", 130, ManagerService.TenantRow::username), 130),
                fixed(column("Room", 100, t -> t.roomNumber() == null ? "No room" : t.roomNumber()), 100),
                fixed(column("Moved in", 120, t -> t.movedInOn() == null ? "-" : Formats.date(t.movedInOn())), 120),
                due, late));
        tenantTable.setItems(visibleTenants);
        tenantTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        tenantTable.setPlaceholder(new Label("No tenants match."));
    }

    private void buildRoomTable() {
        TableColumn<ManagerService.RoomRow, String> rent = fixed(numeric(column("Rent / month", 180, r -> Formats.rentShort(r.monthlyRent(), r.capacity()))), 180);
        roomTable.getColumns().setAll(List.of(
                fixed(column("Room", 90, ManagerService.RoomRow::number), 90),
                fixed(column("Type", 100, ManagerService.RoomRow::roomType), 100),
                fixed(column("Kind", 90, ManagerService.RoomRow::kind), 90),
                fixed(column("People", 90, r -> r.occupants() + " / " + r.capacity()), 90),
                rent,
                column("Description", 360, r -> r.description() == null ? "" : r.description())));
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
        paymentTable.setItems(visiblePayments);
        paymentTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        paymentTable.setPlaceholder(new Label("No payments recorded yet."));
    }

    private void buildHistoryTable() {
        DateTimeFormatter when = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT);
        historyTable.getColumns().setAll(List.of(
                fixed(column("When", 175, r -> when.format(r.when())), 175),
                fixed(column("Who", 200, ManagerService.HistoryRow::actor), 200),
                fixed(column("Action", 160, ManagerService.HistoryRow::action), 160),
                column("Details", 420, ManagerService.HistoryRow::details)));
        historyTable.setItems(visibleHistory);
        historyTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        historyTable.setPlaceholder(new Label("Nothing has been changed yet."));
    }

    private void buildAccountTable() {
        accountTable.getColumns().setAll(List.of(
                column("Email", 260, ManagerService.AccountRow::email),
                fixed(column("Username", 150, ManagerService.AccountRow::username), 150),
                fixed(column("Role", 100, a -> capitalise(a.role().name())), 100),
                fixed(column("Status", 185, a -> !a.active() ? "Turned off" : a.mustChangePassword() ? "Must change password" : "Active"), 185),
                column("Access", 380, ManagerController::accessText)));
        accountTable.setItems(visibleAccounts);
        accountTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        accountTable.setPlaceholder(new Label("No accounts."));
    }

    static String accessText(ManagerService.AccountRow a) {
        return switch (a.role()) {
            case ADMIN -> "Everything, including accounts";
            case MANAGER -> "Everything except accounts";
            case STAFF -> {
                Set<Permission> p = Permission.parse(a.permissions());
                yield p.isEmpty() ? "No permissions yet" : p.stream().map(Permission::label).collect(Collectors.joining(", "));
            }
            case TENANT -> a.roomNumber() == null ? "No room yet" : "Room " + a.roomNumber();
        };
    }

    private static String capitalise(String name) { return name.charAt(0) + name.substring(1).toLowerCase(); }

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
