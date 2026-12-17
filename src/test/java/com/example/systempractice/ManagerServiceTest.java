package com.example.systempractice;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ManagerServiceTest {
    private static final String URL = "jdbc:h2:mem:managers;MODE=MySQL;DB_CLOSE_DELAY=-1";
    private final ManagerService manager = new ManagerService(() -> DriverManager.getConnection(URL), " Boss@Example.com ");

    @BeforeEach void setup() throws SQLException {
        try (Connection c = DriverManager.getConnection(URL)) {
            var s = c.createStatement();
            s.execute("DROP ALL OBJECTS");
            s.execute("CREATE TABLE users (email VARCHAR(254) PRIMARY KEY, username VARCHAR(100), role VARCHAR(20) NOT NULL DEFAULT 'tenant')");
            s.execute("CREATE TABLE rooms (id BIGINT AUTO_INCREMENT PRIMARY KEY, room_number VARCHAR(50) NOT NULL UNIQUE, description VARCHAR(500) NOT NULL DEFAULT '', monthly_rent DECIMAL(10,2) NOT NULL)");
            s.execute("CREATE TABLE tenant_rooms (user_email VARCHAR(254) PRIMARY KEY REFERENCES users(email), room_id BIGINT NOT NULL REFERENCES rooms(id))");
            s.execute("CREATE TABLE rent_payments (id BIGINT AUTO_INCREMENT PRIMARY KEY, user_email VARCHAR(254) REFERENCES users(email), amount DECIMAL(10,2), paid_on DATE, note VARCHAR(500) DEFAULT '')");
            s.execute("CREATE TABLE maintenance_requests (id BIGINT AUTO_INCREMENT PRIMARY KEY, user_email VARCHAR(254) REFERENCES users(email), description VARCHAR(1000), status VARCHAR(30) DEFAULT 'Open', created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
            s.execute("INSERT INTO users VALUES ('boss@example.com', 'boss', 'manager'), ('one@example.com', 'one', 'tenant'), ('two@example.com', 'two', 'tenant')");
            s.execute("INSERT INTO rooms (room_number, description, monthly_rent) VALUES ('101', 'First floor', 2500.00), ('20', 'Attic', 1800.00)");
            s.execute("INSERT INTO tenant_rooms VALUES ('one@example.com', 1)");
        }
    }

    private long roomId(String number) throws SQLException {
        return manager.overview().rooms().stream().filter(r -> r.number().equals(number)).findFirst().orElseThrow().id();
    }

    @Test void onlyManagersMayUseTheService() throws Exception {
        for (String email : new String[] { "one@example.com", "missing@example.com", "" }) {
            ManagerService other = new ManagerService(() -> DriverManager.getConnection(URL), email);
            assertThrows(ManagerService.AccessDeniedException.class, other::overview, email);
            assertThrows(ManagerService.AccessDeniedException.class, () -> other.addRoom("9", "", BigDecimal.ONE), email);
            assertThrows(ManagerService.AccessDeniedException.class, () -> other.setRequestStatus(1, "Closed"), email);
        }
        assertNotNull(manager.overview());
    }

    @Test void overviewListsTenantsRoomsAndTotals() throws Exception {
        manager.recordPayment("one@example.com", new BigDecimal("2500"), LocalDate.of(2026, 12, 3), "Dec");
        manager.recordPayment("two@example.com", new BigDecimal("100.50"), LocalDate.of(2026, 12, 20), "");
        manager.recordPayment("two@example.com", new BigDecimal("999"), LocalDate.of(2026, 11, 30), "Nov");
        var overview = manager.overview(LocalDate.of(2026, 12, 16));

        assertEquals(2, overview.tenants().size()); // the manager is not a tenant
        assertEquals("101", overview.tenants().get(0).roomNumber());
        assertNull(overview.tenants().get(1).roomNumber());
        assertEquals("20", overview.rooms().get(0).number()); // shorter numbers sort first: 20 before 101
        assertEquals(0, overview.rooms().get(0).occupants());
        assertEquals(1, overview.rooms().get(1).occupants());
        assertEquals(0, new BigDecimal("2600.50").compareTo(overview.collectedThisMonth()));
        assertEquals(LocalDate.of(2026, 12, 20), overview.payments().get(0).paidOn()); // newest first
    }

    @Test void roomsCanBeAddedEditedAndDeleted() throws Exception {
        manager.addRoom("  202 ", " Corner ", new BigDecimal("3000"));
        long id = roomId("202");
        manager.updateRoom(id, "203", "Corner, quiet", new BigDecimal("3100.50"));
        var room = manager.overview().rooms().stream().filter(r -> r.id() == id).findFirst().orElseThrow();
        assertEquals("203", room.number());
        assertEquals("Corner, quiet", room.description());
        assertEquals(0, new BigDecimal("3100.50").compareTo(room.monthlyRent()));
        manager.deleteRoom(id);
        assertTrue(manager.overview().rooms().stream().noneMatch(r -> r.id() == id));
        assertThrows(IllegalArgumentException.class, () -> manager.deleteRoom(id)); // already gone
    }

    @Test void roomRulesAreEnforcedWithClearMessages() throws Exception {
        assertEquals("Room 101 already exists.", assertThrows(IllegalArgumentException.class, () -> manager.addRoom("101", "", BigDecimal.TEN)).getMessage());
        long attic = roomId("20");
        assertThrows(IllegalArgumentException.class, () -> manager.updateRoom(attic, "101", "", BigDecimal.TEN)); // clashes with another room
        manager.updateRoom(attic, "20", "Attic, renovated", BigDecimal.TEN); // keeping its own number is fine
        assertThrows(IllegalArgumentException.class, () -> manager.addRoom("  ", "", BigDecimal.TEN));
        assertThrows(IllegalArgumentException.class, () -> manager.addRoom("X1", "", new BigDecimal("-1")));
        assertThrows(IllegalArgumentException.class, () -> manager.addRoom("X1", "", new BigDecimal("1.234")));
        assertThrows(IllegalArgumentException.class, () -> manager.addRoom("X1", "", new BigDecimal("100000000")));
        assertThrows(IllegalArgumentException.class, () -> manager.addRoom("X1", "x".repeat(501), BigDecimal.TEN));
        assertThrows(IllegalArgumentException.class, () -> manager.addRoom("X1", "", null));
        // a room with a tenant in it cannot be deleted
        var e = assertThrows(IllegalArgumentException.class, () -> manager.deleteRoom(roomId("101")));
        assertTrue(e.getMessage().contains("Remove the tenants"));
    }

    @Test void tenantsCanBeAssignedMovedAndRemoved() throws Exception {
        manager.assignRoom(" TWO@example.com ", roomId("20"));
        assertEquals("20", manager.overview().tenants().get(1).roomNumber());
        manager.assignRoom("two@example.com", roomId("101")); // moving replaces the old assignment
        var tenants = manager.overview().tenants();
        assertEquals("101", tenants.get(1).roomNumber());
        assertEquals(2, manager.overview().rooms().get(1).occupants()); // shared rooms are allowed
        manager.unassignRoom("two@example.com");
        assertNull(manager.overview().tenants().get(1).roomNumber());
        manager.unassignRoom("two@example.com"); // removing twice is harmless

        assertThrows(IllegalArgumentException.class, () -> manager.assignRoom("boss@example.com", roomId("20"))); // managers are not tenants
        assertThrows(IllegalArgumentException.class, () -> manager.assignRoom("nobody@example.com", roomId("20")));
        assertThrows(IllegalArgumentException.class, () -> manager.assignRoom("two@example.com", 9999));
    }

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
        assertNull(requests.get(1).roomNumber()); // tenant two has no room
        assertEquals("old closed", requests.get(2).description());

        manager.setRequestStatus(requests.get(0).id(), "Resolved");
        assertEquals("Resolved", manager.overview().requests().stream().filter(r -> r.id() == requests.get(0).id()).findFirst().orElseThrow().status());
        assertThrows(IllegalArgumentException.class, () -> manager.setRequestStatus(requests.get(0).id(), "Done"));
        assertThrows(IllegalArgumentException.class, () -> manager.setRequestStatus(requests.get(0).id(), null));
        assertThrows(IllegalArgumentException.class, () -> manager.setRequestStatus(9999, "Closed"));
    }
}
