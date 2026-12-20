package com.example.systempractice;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ManagerServiceTest {
    private static final String URL = "jdbc:h2:mem:managers;MODE=MySQL;DB_CLOSE_DELAY=-1";
    private static final AccountService.ConnectionFactory CONN = () -> DriverManager.getConnection(URL);
    private final ManagerService manager = new ManagerService(CONN, " Boss@Example.com ");
    private final ManagerService admin = new ManagerService(CONN, "admin@example.com");

    private static ManagerService as(String email) { return new ManagerService(CONN, email); }

    @BeforeEach void setup() throws SQLException {
        try (Connection c = DriverManager.getConnection(URL)) {
            var s = c.createStatement();
            s.execute("DROP ALL OBJECTS");
            s.execute("CREATE TABLE users (email VARCHAR(254) PRIMARY KEY, username VARCHAR(100) UNIQUE, password VARCHAR(255) NOT NULL DEFAULT 'x', role VARCHAR(20) NOT NULL DEFAULT 'tenant', permissions VARCHAR(255) NOT NULL DEFAULT '')");
            s.execute("CREATE TABLE rooms (id BIGINT AUTO_INCREMENT PRIMARY KEY, room_number VARCHAR(50) NOT NULL UNIQUE, description VARCHAR(500) NOT NULL DEFAULT '', monthly_rent DECIMAL(10,2) NOT NULL, room_type VARCHAR(20) NOT NULL DEFAULT 'Standard', capacity INT NOT NULL DEFAULT 1)");
            s.execute("CREATE TABLE tenant_rooms (user_email VARCHAR(254) PRIMARY KEY REFERENCES users(email), room_id BIGINT NOT NULL REFERENCES rooms(id))");
            s.execute("CREATE TABLE rent_payments (id BIGINT AUTO_INCREMENT PRIMARY KEY, user_email VARCHAR(254) REFERENCES users(email), amount DECIMAL(10,2), paid_on DATE, note VARCHAR(500) DEFAULT '')");
            s.execute("CREATE TABLE maintenance_requests (id BIGINT AUTO_INCREMENT PRIMARY KEY, user_email VARCHAR(254) REFERENCES users(email), description VARCHAR(1000), status VARCHAR(30) DEFAULT 'Open', created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
            s.execute("CREATE TABLE audit_log (id BIGINT AUTO_INCREMENT PRIMARY KEY, occurred_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, actor_email VARCHAR(254) NOT NULL, action VARCHAR(60) NOT NULL, details VARCHAR(500) NOT NULL DEFAULT '')");
            s.execute("INSERT INTO users (email, username, role, permissions) VALUES "
                    + "('boss@example.com', 'boss', 'manager', ''), ('admin@example.com', 'admin', 'admin', ''), "
                    + "('clerk@example.com', 'clerk', 'staff', 'REQUESTS,HISTORY'), ('nobody@example.com', 'nobody', 'staff', ''), "
                    + "('one@example.com', 'one', 'tenant', ''), ('two@example.com', 'two', 'tenant', '')");
            s.execute("INSERT INTO rooms (room_number, description, monthly_rent, room_type, capacity) VALUES ('101', 'First floor', 2500.00, 'Standard', 1), ('20', 'Attic', 1800.00, 'Standard', 2), ('PH', 'Penthouse', 9000.00, 'Premium', 3)");
            s.execute("INSERT INTO tenant_rooms VALUES ('one@example.com', 1)");
        }
    }

    private long roomId(String number) throws SQLException {
        return manager.overview().rooms().stream().filter(r -> r.number().equals(number)).findFirst().orElseThrow().id();
    }

    private List<String> actions() throws SQLException {
        return manager.overview().history().stream().map(h -> h.action()).toList();
    }

    // ---------- who may do what ----------

    @Test void tenantsAndUnknownAccountsHaveNoStaffAccess() throws Exception {
        for (String email : new String[] { "one@example.com", "missing@example.com", "" }) {
            ManagerService other = as(email);
            assertThrows(ManagerService.AccessDeniedException.class, other::overview, email);
            assertThrows(ManagerService.AccessDeniedException.class, () -> other.addRoom("9", "", BigDecimal.ONE, "Standard", 1), email);
            assertThrows(ManagerService.AccessDeniedException.class, () -> other.setRequestStatus(1, "Closed"), email);
        }
        assertNotNull(manager.overview());
    }

    @Test void staffCanOnlyDoWhatTheirPermissionsAllow() throws Exception {
        ManagerService clerk = as("clerk@example.com"); // REQUESTS, HISTORY
        var overview = clerk.overview();
        assertTrue(overview.access().has(Permission.REQUESTS));
        assertFalse(overview.access().has(Permission.ROOMS));
        assertTrue(overview.rooms().isEmpty());       // not allowed to see rooms
        assertTrue(overview.tenants().isEmpty());
        assertTrue(overview.payments().isEmpty());
        assertTrue(overview.accounts().isEmpty());
        assertEquals(0, BigDecimal.ZERO.compareTo(overview.collectedThisMonth()));

        assertThrows(ManagerService.AccessDeniedException.class, () -> clerk.addRoom("X", "", BigDecimal.ONE, "Standard", 1));
        assertThrows(ManagerService.AccessDeniedException.class, () -> clerk.assignRoom("two@example.com", 2));
        assertThrows(ManagerService.AccessDeniedException.class, () -> clerk.recordPayment("one@example.com", BigDecimal.TEN, LocalDate.now(), ""));
        assertThrows(ManagerService.AccessDeniedException.class, () -> clerk.createStaffAccount("n@example.com", "n", "password123", AccountService.Role.MANAGER, Set.of()));

        try (Connection c = DriverManager.getConnection(URL)) {
            c.createStatement().execute("INSERT INTO maintenance_requests (user_email, description) VALUES ('one@example.com', 'Leak')");
        }
        clerk.setRequestStatus(clerk.overview().requests().get(0).id(), "Resolved"); // allowed
        assertEquals("Request status changed", clerk.overview().history().get(0).action());
        assertEquals("clerk@example.com", clerk.overview().history().get(0).actor());
    }

    @Test void staffWithoutAnyPermissionCanOpenTheDashboardButDoNothing() throws Exception {
        ManagerService none = as("nobody@example.com");
        var overview = none.overview();
        assertTrue(overview.access().permissions().isEmpty());
        assertTrue(overview.requests().isEmpty() && overview.rooms().isEmpty() && overview.history().isEmpty());
        assertThrows(ManagerService.AccessDeniedException.class, () -> none.setRequestStatus(1, "Closed"));
    }

    @Test void permissionsAreReadFreshSoRevokingTakesEffectImmediately() throws Exception {
        ManagerService clerk = as("clerk@example.com");
        assertTrue(clerk.overview().access().has(Permission.REQUESTS));
        try (Connection c = DriverManager.getConnection(URL)) { c.createStatement().execute("UPDATE users SET permissions = 'HISTORY' WHERE email = 'clerk@example.com'"); }
        assertFalse(clerk.overview().access().has(Permission.REQUESTS));
        try (Connection c = DriverManager.getConnection(URL)) { c.createStatement().execute("UPDATE users SET role = 'tenant' WHERE email = 'clerk@example.com'"); }
        assertThrows(ManagerService.AccessDeniedException.class, clerk::overview);
    }

    @Test void managersGetEverythingExceptAccountsAndAdminsGetAccountsToo() throws Exception {
        assertTrue(manager.overview().access().has(Permission.PAYMENTS));
        assertTrue(manager.overview().accounts().isEmpty());
        assertThrows(ManagerService.AccessDeniedException.class, () -> manager.createStaffAccount("n@example.com", "n", "password123", AccountService.Role.STAFF, Set.of(Permission.ROOMS)));
        assertThrows(ManagerService.AccessDeniedException.class, () -> manager.setAccountAccess("one@example.com", AccountService.Role.STAFF, Set.of(Permission.ROOMS)));
        assertEquals(6, admin.overview().accounts().size()); // staff, managers, admins and tenants, all visible to the admin
    }

    // ---------- overview ----------

    @Test void overviewListsTenantsRoomsAndTotals() throws Exception {
        manager.recordPayment("one@example.com", new BigDecimal("2500"), LocalDate.of(2026, 12, 3), "Dec");
        manager.recordPayment("two@example.com", new BigDecimal("100.50"), LocalDate.of(2026, 12, 20), "");
        manager.recordPayment("two@example.com", new BigDecimal("999"), LocalDate.of(2026, 11, 30), "Nov");
        var overview = manager.overview(LocalDate.of(2026, 12, 16));

        assertEquals(2, overview.tenants().size()); // staff are not tenants
        assertEquals("101", overview.tenants().get(0).roomNumber());
        assertNull(overview.tenants().get(1).roomNumber());
        assertEquals(List.of("20", "PH", "101"), overview.rooms().stream().map(r -> r.number()).toList()); // shorter numbers first, then alphabetical
        assertEquals("Premium", overview.rooms().get(1).roomType());
        assertEquals("Shared", overview.rooms().get(1).kind());
        assertEquals(2, overview.rooms().get(0).freeSpaces());
        assertEquals(0, new BigDecimal("2600.50").compareTo(overview.collectedThisMonth()));
        assertEquals(LocalDate.of(2026, 12, 20), overview.payments().get(0).paidOn()); // newest first
    }

    // ---------- rooms ----------

    @Test void roomsCanBeAddedEditedAndDeleted() throws Exception {
        manager.addRoom("  202 ", " Corner ", new BigDecimal("3000"), "Premium", 2);
        long id = roomId("202");
        manager.updateRoom(id, "203", "Corner, quiet", new BigDecimal("3100.50"), "Standard", 4);
        var room = manager.overview().rooms().stream().filter(r -> r.id() == id).findFirst().orElseThrow();
        assertEquals("203", room.number());
        assertEquals("Corner, quiet", room.description());
        assertEquals("Standard", room.roomType());
        assertEquals(4, room.capacity());
        assertEquals(0, new BigDecimal("3100.50").compareTo(room.monthlyRent()));
        manager.deleteRoom(id);
        assertTrue(manager.overview().rooms().stream().noneMatch(r -> r.id() == id));
        assertThrows(IllegalArgumentException.class, () -> manager.deleteRoom(id));
        assertTrue(actions().containsAll(List.of("Room added", "Room updated", "Room deleted")));
    }

    @Test void roomRulesAreEnforcedWithClearMessages() throws Exception {
        BigDecimal ten = BigDecimal.TEN;
        assertEquals("Room 101 already exists.", assertThrows(IllegalArgumentException.class, () -> manager.addRoom("101", "", ten, "Standard", 1)).getMessage());
        long attic = roomId("20");
        assertThrows(IllegalArgumentException.class, () -> manager.updateRoom(attic, "101", "", ten, "Standard", 2));
        manager.updateRoom(attic, "20", "Attic, renovated", ten, "Standard", 2); // keeping its own number is fine
        assertThrows(IllegalArgumentException.class, () -> manager.addRoom("  ", "", ten, "Standard", 1));
        assertThrows(IllegalArgumentException.class, () -> manager.addRoom("X1", "", new BigDecimal("-1"), "Standard", 1));
        assertThrows(IllegalArgumentException.class, () -> manager.addRoom("X1", "", new BigDecimal("1.234"), "Standard", 1));
        assertThrows(IllegalArgumentException.class, () -> manager.addRoom("X1", "", new BigDecimal("100000000"), "Standard", 1));
        assertThrows(IllegalArgumentException.class, () -> manager.addRoom("X1", "x".repeat(501), ten, "Standard", 1));
        assertThrows(IllegalArgumentException.class, () -> manager.addRoom("X1", "", null, "Standard", 1));
        assertThrows(IllegalArgumentException.class, () -> manager.addRoom("X1", "", ten, "Deluxe", 1));
        assertThrows(IllegalArgumentException.class, () -> manager.addRoom("X1", "", ten, null, 1));
        assertThrows(IllegalArgumentException.class, () -> manager.addRoom("X1", "", ten, "Standard", 0));
        assertThrows(IllegalArgumentException.class, () -> manager.addRoom("X1", "", ten, "Standard", 21));
        var e = assertThrows(IllegalArgumentException.class, () -> manager.deleteRoom(roomId("101")));
        assertTrue(e.getMessage().contains("Remove the tenants"));
    }

    @Test void capacityCannotDropBelowTheNumberOfTenantsInTheRoom() throws Exception {
        manager.assignRoom("two@example.com", roomId("20"));
        long attic = roomId("20");
        var e = assertThrows(IllegalArgumentException.class, () -> manager.updateRoom(attic, "20", "", BigDecimal.TEN, "Standard", 0));
        assertEquals("Capacity must be between 1 and 20 people.", e.getMessage());
        manager.assignRoom("one@example.com", attic); // moves one out of 101 and into the attic: now 2 tenants
        var low = assertThrows(IllegalArgumentException.class, () -> manager.updateRoom(attic, "20", "", BigDecimal.TEN, "Standard", 1));
        assertTrue(low.getMessage().contains("cannot be lower than 2"));
        manager.updateRoom(attic, "20", "", BigDecimal.TEN, "Premium", 2); // exactly full is allowed
    }

    // ---------- tenants and capacity ----------

    @Test void tenantsCanBeAssignedMovedAndRemovedWithinCapacity() throws Exception {
        manager.assignRoom(" TWO@example.com ", roomId("20"));
        assertEquals("20", manager.overview().tenants().get(1).roomNumber());
        manager.assignRoom("two@example.com", roomId("PH")); // moving replaces the old assignment
        assertEquals("PH", manager.overview().tenants().get(1).roomNumber());
        assertEquals(0, manager.overview().rooms().stream().filter(r -> r.number().equals("20")).findFirst().orElseThrow().occupants());
        manager.unassignRoom("two@example.com");
        assertNull(manager.overview().tenants().get(1).roomNumber());
        manager.unassignRoom("two@example.com"); // removing twice is harmless

        assertThrows(IllegalArgumentException.class, () -> manager.assignRoom("boss@example.com", roomId("20")));
        assertThrows(IllegalArgumentException.class, () -> manager.assignRoom("nobody@example.com", roomId("20")));
        assertThrows(IllegalArgumentException.class, () -> manager.assignRoom("nobody2@example.com", roomId("20")));
        assertThrows(IllegalArgumentException.class, () -> manager.assignRoom("two@example.com", 9999));
    }

    @Test void aFullRoomRefusesAnotherTenantButAllowsTheSameTenantAgain() throws Exception {
        var e = assertThrows(IllegalArgumentException.class, () -> manager.assignRoom("two@example.com", roomId("101"))); // private, taken
        assertEquals("Room 101 is full.", e.getMessage());
        manager.assignRoom("one@example.com", roomId("101")); // re-assigning the occupant to their own room is not "full"
        assertNull(manager.overview().tenants().get(1).roomNumber());

        long attic = roomId("20");
        try (Connection c = DriverManager.getConnection(URL)) { c.createStatement().execute("INSERT INTO users (email, username) VALUES ('three@example.com', 'three')"); }
        manager.assignRoom("two@example.com", attic);
        manager.assignRoom("three@example.com", attic);
        try (Connection c = DriverManager.getConnection(URL)) { c.createStatement().execute("INSERT INTO users (email, username) VALUES ('four@example.com', 'four')"); }
        assertEquals("Room 20 is full.", assertThrows(IllegalArgumentException.class, () -> manager.assignRoom("four@example.com", attic)).getMessage());
    }

    // ---------- payments and requests ----------

    @Test void paymentsAreValidatedRecordedAndDeleted() throws Exception {
        manager.recordPayment("one@example.com", new BigDecimal("2500"), LocalDate.of(2026, 12, 1), "  December  ");
        var payment = manager.overview().payments().get(0);
        assertEquals("December", payment.note());
        assertEquals("one@example.com", payment.email());

        assertThrows(IllegalArgumentException.class, () -> manager.recordPayment("one@example.com", BigDecimal.ZERO, LocalDate.now(), ""));
        assertThrows(IllegalArgumentException.class, () -> manager.recordPayment("one@example.com", new BigDecimal("-5"), LocalDate.now(), ""));
        assertThrows(IllegalArgumentException.class, () -> manager.recordPayment("one@example.com", BigDecimal.TEN, null, ""));
        assertThrows(IllegalArgumentException.class, () -> manager.recordPayment("", BigDecimal.TEN, LocalDate.now(), ""));
        assertThrows(IllegalArgumentException.class, () -> manager.recordPayment("boss@example.com", BigDecimal.TEN, LocalDate.now(), ""));
        assertEquals(1, manager.overview().payments().size());

        manager.deletePayment(payment.id());
        assertTrue(manager.overview().payments().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> manager.deletePayment(payment.id()));
    }

    @Test void maintenanceStatusCanBeChangedAndRequestsAreOrderedForTriage() throws Exception {
        try (Connection c = DriverManager.getConnection(URL)) {
            c.createStatement().execute("INSERT INTO maintenance_requests (user_email, description, status, created_at) VALUES "
                    + "('one@example.com', 'old closed', 'Closed', '2026-01-01 10:00:00'), "
                    + "('two@example.com', 'working on it', 'In Progress', '2026-02-01 10:00:00'), "
                    + "('one@example.com', 'brand new', 'Open', '2026-03-01 10:00:00')");
        }
        var requests = manager.overview().requests();
        assertEquals("brand new", requests.get(0).description());
        assertEquals("101", requests.get(0).roomNumber());
        assertEquals("working on it", requests.get(1).description());
        assertNull(requests.get(1).roomNumber());
        assertEquals("old closed", requests.get(2).description());

        manager.setRequestStatus(requests.get(0).id(), "Resolved");
        assertEquals("Resolved", manager.overview().requests().stream().filter(r -> r.id() == requests.get(0).id()).findFirst().orElseThrow().status());
        assertThrows(IllegalArgumentException.class, () -> manager.setRequestStatus(requests.get(0).id(), "Done"));
        assertThrows(IllegalArgumentException.class, () -> manager.setRequestStatus(requests.get(0).id(), null));
        assertThrows(IllegalArgumentException.class, () -> manager.setRequestStatus(9999, "Closed"));
        assertTrue(manager.overview().history().get(0).details().contains("Open to Resolved"));
    }

    // ---------- history ----------

    @Test void everyChangeIsRecordedWithWhoDidItAndRefusedChangesAreNot() throws Exception {
        manager.addRoom("301", "", new BigDecimal("1000"), "Standard", 1);
        manager.assignRoom("two@example.com", roomId("301"));
        manager.recordPayment("two@example.com", new BigDecimal("1000"), LocalDate.of(2026, 12, 1), "");
        manager.unassignRoom("two@example.com");
        assertThrows(IllegalArgumentException.class, () -> manager.assignRoom("two@example.com", roomId("101"))); // full: must not be logged
        var history = manager.overview().history();
        assertEquals(List.of("Room removed", "Payment recorded", "Room assigned", "Room added"), history.stream().map(h -> h.action()).toList());
        assertTrue(history.stream().allMatch(h -> h.actor().equals("boss@example.com")));
        assertTrue(history.get(1).details().contains("1,000.00"));
        assertTrue(history.get(2).details().contains("two@example.com") && history.get(2).details().contains("301"));
    }

    @Test void aChangeIsUndoneIfItsHistoryLineCannotBeWritten() throws Exception {
        // The change and its audit line share one transaction: if the audit write fails, the change must not stick.
        try (Connection c = DriverManager.getConnection(URL)) { c.createStatement().execute("DROP TABLE audit_log"); }
        assertThrows(SQLException.class, () -> manager.recordPayment("one@example.com", BigDecimal.TEN, LocalDate.now(), ""));
        try (Connection c = DriverManager.getConnection(URL)) {
            c.createStatement().execute("CREATE TABLE audit_log (id BIGINT AUTO_INCREMENT PRIMARY KEY, occurred_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, actor_email VARCHAR(254) NOT NULL, action VARCHAR(60) NOT NULL, details VARCHAR(500) NOT NULL DEFAULT '')");
        }
        assertTrue(manager.overview().payments().isEmpty());
        assertTrue(manager.overview().history().isEmpty());
    }

    @Test void historyIsHiddenFromStaffWithoutThePermission() throws Exception {
        manager.addRoom("301", "", BigDecimal.TEN, "Standard", 1);
        try (Connection c = DriverManager.getConnection(URL)) { c.createStatement().execute("UPDATE users SET permissions = 'REQUESTS' WHERE email = 'clerk@example.com'"); }
        assertTrue(as("clerk@example.com").overview().history().isEmpty());
    }

    // ---------- accounts ----------

    @Test void adminsCanCreateStaffAndManagerAccounts() throws Exception {
        admin.createStaffAccount(" New.Staff@Example.com ", "newstaff", "password123", AccountService.Role.STAFF, EnumSet.of(Permission.REQUESTS, Permission.PAYMENTS));
        admin.createStaffAccount("deputy@example.com", "deputy", "password123", AccountService.Role.MANAGER, EnumSet.of(Permission.ROOMS)); // permissions are ignored for managers
        var accounts = admin.overview().accounts();
        var staff = accounts.stream().filter(a -> a.email().equals("new.staff@example.com")).findFirst().orElseThrow();
        assertEquals(AccountService.Role.STAFF, staff.role());
        assertEquals("PAYMENTS,REQUESTS", staff.permissions()); // stored in a fixed order
        assertEquals("", accounts.stream().filter(a -> a.email().equals("deputy@example.com")).findFirst().orElseThrow().permissions());
        // the new account can sign in with the temporary password and can use exactly what it was given
        assertEquals(AccountService.Role.STAFF, new AccountService(CONN).authenticate("new.staff@example.com", "password123").orElseThrow());
        assertTrue(as("new.staff@example.com").overview().access().has(Permission.PAYMENTS));
        assertFalse(as("new.staff@example.com").overview().access().has(Permission.ROOMS));
        assertEquals("Account created", admin.overview().history().get(0).action());
    }

    @Test void accountCreationIsValidated() throws Exception {
        Set<Permission> some = EnumSet.of(Permission.ROOMS);
        assertThrows(IllegalArgumentException.class, () -> admin.createStaffAccount("bad-email", "u", "password123", AccountService.Role.STAFF, some));
        assertThrows(IllegalArgumentException.class, () -> admin.createStaffAccount("a@example.com", " ", "password123", AccountService.Role.STAFF, some));
        assertThrows(IllegalArgumentException.class, () -> admin.createStaffAccount("a@example.com", "u", "short", AccountService.Role.STAFF, some));
        assertThrows(IllegalArgumentException.class, () -> admin.createStaffAccount("a@example.com", "u", "password123", AccountService.Role.STAFF, EnumSet.noneOf(Permission.class)));
        assertThrows(IllegalArgumentException.class, () -> admin.createStaffAccount("a@example.com", "u", "password123", AccountService.Role.ADMIN, some));
        assertThrows(IllegalArgumentException.class, () -> admin.createStaffAccount("a@example.com", "u", "password123", AccountService.Role.TENANT, some));
        assertThrows(IllegalArgumentException.class, () -> admin.createStaffAccount("one@example.com", "fresh", "password123", AccountService.Role.STAFF, some)); // email taken
        assertThrows(IllegalArgumentException.class, () -> admin.createStaffAccount("a@example.com", "one", "password123", AccountService.Role.STAFF, some)); // username taken
        assertEquals(6, admin.overview().accounts().size());
    }

    @Test void adminsCanChangeAccessButNotAdminsOrThemselves() throws Exception {
        admin.setAccountAccess("one@example.com", AccountService.Role.STAFF, EnumSet.of(Permission.TENANTS, Permission.HISTORY));
        var promoted = admin.overview().accounts().stream().filter(a -> a.email().equals("one@example.com")).findFirst().orElseThrow();
        assertEquals(AccountService.Role.STAFF, promoted.role());
        assertEquals("TENANTS,HISTORY", promoted.permissions());
        assertTrue(as("one@example.com").overview().access().has(Permission.TENANTS));

        admin.setAccountAccess("one@example.com", AccountService.Role.MANAGER, Set.of());
        assertTrue(as("one@example.com").overview().access().has(Permission.ROOMS));
        admin.setAccountAccess("one@example.com", AccountService.Role.TENANT, Set.of());
        assertThrows(ManagerService.AccessDeniedException.class, () -> as("one@example.com").overview());

        assertThrows(IllegalArgumentException.class, () -> admin.setAccountAccess("admin@example.com", AccountService.Role.STAFF, Set.of(Permission.ROOMS))); // yourself
        try (Connection c = DriverManager.getConnection(URL)) { c.createStatement().execute("INSERT INTO users (email, username, role) VALUES ('other-admin@example.com', 'oa', 'admin')"); }
        assertThrows(IllegalArgumentException.class, () -> admin.setAccountAccess("other-admin@example.com", AccountService.Role.TENANT, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> admin.setAccountAccess("one@example.com", AccountService.Role.ADMIN, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> admin.setAccountAccess("one@example.com", AccountService.Role.STAFF, Set.of())); // staff need a permission
        assertThrows(IllegalArgumentException.class, () -> admin.setAccountAccess("ghost@example.com", AccountService.Role.TENANT, Set.of()));
        assertEquals(3, admin.overview().history().stream().filter(h -> h.action().equals("Access changed")).count());
    }
}
