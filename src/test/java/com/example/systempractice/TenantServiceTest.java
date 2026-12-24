package com.example.systempractice;

import static org.junit.jupiter.api.Assertions.*;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TenantServiceTest {
    private static final String URL = "jdbc:h2:mem:tenants;MODE=MySQL;DB_CLOSE_DELAY=-1";
    private final TenantService service = new TenantService(() -> DriverManager.getConnection(URL));

    @BeforeEach void setup() throws SQLException {
        try (Connection c = DriverManager.getConnection(URL)) {
            var s = c.createStatement();
            s.execute("DROP ALL OBJECTS");
            s.execute("CREATE TABLE users (email VARCHAR(254) PRIMARY KEY, role VARCHAR(20) NOT NULL DEFAULT 'tenant')");
            s.execute("CREATE TABLE rooms (id BIGINT PRIMARY KEY, room_number VARCHAR(50), description VARCHAR(500), monthly_rent DECIMAL(10,2), room_type VARCHAR(20) NOT NULL DEFAULT 'Standard', capacity INT NOT NULL DEFAULT 1)");
            s.execute("CREATE TABLE tenant_rooms (user_email VARCHAR(254) PRIMARY KEY REFERENCES users(email), room_id BIGINT REFERENCES rooms(id), moved_in_on DATE NOT NULL DEFAULT CURRENT_DATE)");
            s.execute("CREATE TABLE rent_charges (id BIGINT AUTO_INCREMENT PRIMARY KEY, user_email VARCHAR(254) NOT NULL REFERENCES users(email), period DATE NOT NULL, amount DECIMAL(10,2) NOT NULL, room_number VARCHAR(50) NOT NULL DEFAULT '', UNIQUE (user_email, period))");
            s.execute("CREATE TABLE rent_payments (id BIGINT AUTO_INCREMENT PRIMARY KEY, user_email VARCHAR(254) REFERENCES users(email), amount DECIMAL(10,2), paid_on DATE, note VARCHAR(500))");
            s.execute("CREATE TABLE maintenance_requests (id BIGINT AUTO_INCREMENT PRIMARY KEY, user_email VARCHAR(254) REFERENCES users(email), description VARCHAR(1000), status VARCHAR(30) DEFAULT 'Open', priority VARCHAR(10) NOT NULL DEFAULT 'Normal', staff_note VARCHAR(500) NOT NULL DEFAULT '', created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
            s.execute("CREATE TABLE audit_log (id BIGINT AUTO_INCREMENT PRIMARY KEY, occurred_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, actor_email VARCHAR(254), action VARCHAR(60), details VARCHAR(500))");
            s.execute("INSERT INTO users (email) VALUES ('one@example.com'), ('two@example.com'), ('three@example.com')");
            s.execute("INSERT INTO users VALUES ('boss@example.com', 'manager')");
            s.execute("INSERT INTO rooms VALUES (1, '101', 'First floor', 250.00, 'Standard', 1), (2, '201', 'Suite', 900.00, 'Premium', 2), (3, '202', 'Twin', 400.00, 'Standard', 2)");
            s.execute("INSERT INTO tenant_rooms (user_email, room_id) VALUES ('one@example.com', 1)");
            s.execute("INSERT INTO rent_payments (user_email, amount, paid_on, note) VALUES ('one@example.com', 200.00, '2026-01-01', 'January'), ('two@example.com', 300.00, '2026-02-01', '')");
        }
    }

    @Test void tenantSeesOnlyOwnRecords() throws Exception {
        assertEquals("101", service.room("one@example.com").orElseThrow().number());
        assertTrue(service.room("two@example.com").isEmpty());
        assertEquals("January", service.payments("one@example.com").get(0).note());
        assertEquals(1, service.payments("two@example.com").size());
        service.submitRequest("one@example.com", "  Leaking tap  ");
        assertEquals("Leaking tap", service.requests("one@example.com").get(0).description());
        assertEquals("Open", service.requests("one@example.com").get(0).status());
        assertTrue(service.requests("two@example.com").isEmpty());
        assertThrows(SQLException.class, () -> service.submitRequest("missing@example.com", "Problem"));
    }

    @Test void invalidRequestsAreRejected() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> service.submitRequest("one@example.com", "   "));
        assertThrows(IllegalArgumentException.class, () -> service.submitRequest("one@example.com", "x".repeat(1001)));
        assertTrue(service.requests("one@example.com").isEmpty());
    }

    @Test void emailAndRequestInputAreNormalized() throws Exception {
        assertEquals("101", service.room("  ONE@EXAMPLE.COM ").orElseThrow().number());
        assertEquals(1, service.payments(" TWO@EXAMPLE.COM ").size());
        service.submitRequest(" ONE@EXAMPLE.COM ", "  New issue  ");
        assertEquals("New issue", service.requests("one@example.com").get(0).description());
        assertThrows(IllegalArgumentException.class, () -> service.submitRequest(" ", "Problem"));
        assertThrows(IllegalArgumentException.class, () -> service.submitRequest("one@example.com", null));
    }

    @Test void dashboardLoadsEverythingForOneTenantOnly() throws Exception {
        service.submitRequest("one@example.com", "Leaking tap");
        var dashboard = service.dashboard(" ONE@example.com ");
        assertEquals("101", dashboard.room().orElseThrow().number());
        assertEquals(1, dashboard.payments().size());
        assertEquals(1, dashboard.requests().size());

        var other = service.dashboard("two@example.com");
        assertTrue(other.room().isEmpty());
        assertEquals(1, other.payments().size());
        assertTrue(other.requests().isEmpty());
    }

    @Test void dashboardForBlankEmailIsEmptyAndNeedsNoDatabase() throws Exception {
        TenantService offline = new TenantService(() -> { throw new SQLException("must not connect"); });
        var dashboard = offline.dashboard("  ");
        assertTrue(dashboard.room().isEmpty());
        assertTrue(dashboard.payments().isEmpty());
        assertTrue(dashboard.requests().isEmpty());
    }

    @Test void roomDetailsIncludeTypeAndKind() throws Exception {
        var room = service.room("one@example.com").orElseThrow();
        assertEquals("Standard", room.roomType());
        assertEquals("Private", room.kind());
    }

    @Test void availableRoomsListsOnlyRoomsWithFreeSpace() throws Exception {
        var rooms = service.availableRooms();
        // 101 is private and taken; 201 and 202 are empty shared rooms
        assertEquals(java.util.List.of("202", "201"), rooms.stream().map(TenantService.RoomOption::number).toList()); // cheapest first
        assertEquals("Shared", rooms.get(0).kind());
        assertEquals(2, rooms.get(0).freeSpaces());
        service.selectRoom("two@example.com", 3);
        assertEquals(1, service.availableRooms().stream().filter(r -> r.number().equals("202")).findFirst().orElseThrow().freeSpaces());
    }

    @Test void dashboardOffersRoomsOnlyWhileTheTenantHasNone() throws Exception {
        assertTrue(service.dashboard("one@example.com").availableRooms().isEmpty());
        assertEquals(2, service.dashboard("two@example.com").availableRooms().size());
    }

    @Test void tenantCanChooseARoomAndItIsRecordedInTheHistory() throws Exception {
        service.selectRoom(" TWO@example.com ", 2);
        assertEquals("201", service.room("two@example.com").orElseThrow().number());
        try (Connection c = DriverManager.getConnection(URL); var rs = c.createStatement().executeQuery("SELECT actor_email, action FROM audit_log")) {
            assertTrue(rs.next());
            assertEquals("two@example.com", rs.getString(1));
            assertEquals("Room chosen", rs.getString(2));
            assertFalse(rs.next());
        }
    }

    @Test void fullRoomsAndSecondChoicesAreRefused() throws Exception {
        var full = assertThrows(IllegalArgumentException.class, () -> service.selectRoom("two@example.com", 1)); // 101 is private and taken
        assertEquals("Room 101 is full.", full.getMessage());
        service.selectRoom("two@example.com", 2);
        service.selectRoom("three@example.com", 2); // a shared room takes two
        service.submitRequest("one@example.com", "x");
        var again = assertThrows(IllegalArgumentException.class, () -> service.selectRoom("two@example.com", 3));
        assertTrue(again.getMessage().contains("already have a room"));
        assertThrows(IllegalArgumentException.class, () -> service.selectRoom("boss@example.com", 3)); // staff are not tenants
        assertThrows(IllegalArgumentException.class, () -> service.selectRoom("two@example.com", 999)); // unknown room (and already has one)
        // nothing leaked into the history for refused attempts
        try (Connection c = DriverManager.getConnection(URL); var rs = c.createStatement().executeQuery("SELECT COUNT(*) FROM audit_log")) {
            rs.next();
            assertEquals(2, rs.getInt(1));
        }
    }

    @Test void theLastSpaceCanOnlyBeTakenOnce() throws Exception {
        service.selectRoom("two@example.com", 2);
        service.selectRoom("three@example.com", 2);
        try (Connection c = DriverManager.getConnection(URL)) { c.createStatement().execute("INSERT INTO users (email) VALUES ('four@example.com')"); }
        var e = assertThrows(IllegalArgumentException.class, () -> service.selectRoom("four@example.com", 2));
        assertEquals("Room 201 is full.", e.getMessage());
        assertTrue(service.room("four@example.com").isEmpty());
    }

    // ---------- rent summary, priority and staff notes ----------

    @Test void dashboardShowsWhatTheTenantOwesAndWhatIsOverdue() throws Exception {
        java.time.LocalDate now = java.time.LocalDate.now();
        try (Connection c = DriverManager.getConnection(URL)) {
            c.createStatement().execute("UPDATE tenant_rooms SET moved_in_on = '" + now.minusMonths(2) + "' WHERE user_email = 'one@example.com'");
        }
        var rent = service.dashboard("one@example.com").rent();
        assertEquals(0, new java.math.BigDecimal("750").compareTo(rent.due())); // three months of the 250 room
        assertTrue(rent.overdue().compareTo(new java.math.BigDecimal("500")) >= 0); // the two earlier months are certainly overdue
        assertEquals(now.minusMonths(2), rent.movedInOn());
        assertEquals(0, new java.math.BigDecimal("750").compareTo(service.dashboard("one@example.com").rent().due())); // reloading never charges twice
        // the payment recorded in setup is from before the first charged month or counts toward it: pay everything off
        try (Connection c = DriverManager.getConnection(URL)) {
            c.createStatement().execute("INSERT INTO rent_payments (user_email, amount, paid_on, note) VALUES ('one@example.com', 750, '" + now + "', 'all')");
        }
        var paid = service.dashboard("one@example.com").rent();
        assertEquals(0, java.math.BigDecimal.ZERO.compareTo(paid.due()));
        assertEquals(0, java.math.BigDecimal.ZERO.compareTo(paid.overdue()));
    }

    @Test void aTenantWithoutARoomOwesNothing() throws Exception {
        var rent = service.dashboard("two@example.com").rent();
        assertEquals(0, java.math.BigDecimal.ZERO.compareTo(rent.due()));
        assertNull(rent.movedInOn());
    }

    @Test void requestsCarryAPriorityAndShowTheStaffNote() throws Exception {
        service.submitRequest("one@example.com", "Heater is noisy");
        service.submitRequest("one@example.com", "No water at all", "Urgent");
        var requests = service.dashboard("one@example.com").requests();
        assertEquals(2, requests.size());
        assertEquals("Urgent", requests.stream().filter(r -> r.description().equals("No water at all")).findFirst().orElseThrow().priority());
        assertEquals("Normal", requests.stream().filter(r -> r.description().equals("Heater is noisy")).findFirst().orElseThrow().priority());
        assertThrows(IllegalArgumentException.class, () -> service.submitRequest("one@example.com", "x", "Whenever"));
        assertThrows(IllegalArgumentException.class, () -> service.submitRequest("one@example.com", "x", null));
        try (Connection c = DriverManager.getConnection(URL)) { c.createStatement().execute("UPDATE maintenance_requests SET staff_note = 'Plumber on Tuesday' WHERE description = 'No water at all'"); }
        assertEquals("Plumber on Tuesday", service.dashboard("one@example.com").requests().stream().filter(r -> r.description().equals("No water at all")).findFirst().orElseThrow().staffNote());
    }
}
