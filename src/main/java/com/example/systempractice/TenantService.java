package com.example.systempractice;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class TenantService {
    public record Room(String number, String description, BigDecimal monthlyRent, String roomType, int capacity) {
        public String kind() { return capacity > 1 ? "Shared" : "Private"; }
    }
    /** A room that still has at least one free space. */
    public record RoomOption(long id, String number, String description, BigDecimal monthlyRent, String roomType, int capacity, int occupants) {
        public String kind() { return capacity > 1 ? "Shared" : "Private"; }
        public int freeSpaces() { return Math.max(0, capacity - occupants); }
    }
    public record Payment(BigDecimal amount, LocalDate paidOn, String note) { }
    public record Request(String description, String status, String priority, String staffNote, LocalDateTime createdAt) { }
    /** What the tenant owes. due is everything unpaid; overdue is the part that is past its grace period. */
    public record RentSummary(BigDecimal due, BigDecimal overdue, BigDecimal credit, LocalDate movedInOn) {
        static final RentSummary NONE = new RentSummary(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null);
    }
    /** Everything the tenant screen shows, loaded together over a single connection. */
    public record Dashboard(Optional<Room> room, List<Payment> payments, List<Request> requests, List<RoomOption> availableRooms, RentSummary rent) { }
    private final AccountService.ConnectionFactory connections;
    public TenantService(AccountService.ConnectionFactory connections) { this.connections = connections; }

    public Dashboard dashboard(String email) throws SQLException {
        email = normalizeEmail(email);
        if (email.isEmpty()) return new Dashboard(Optional.empty(), List.of(), List.of(), List.of(), RentSummary.NONE);
        try (Connection conn = connections.open()) {
            LocalDate today = LocalDate.now();
            RentCharges.generate(conn, today, email);
            Optional<Room> room = room(conn, email);
            // Rooms to choose from are only needed while the tenant has none.
            return new Dashboard(room, payments(conn, email), requests(conn, email), room.isPresent() ? List.of() : availableRooms(conn), rentSummary(conn, email, today));
        }
    }

    public Optional<Room> room(String email) throws SQLException {
        email = normalizeEmail(email);
        if (email.isEmpty()) return Optional.empty();
        try (Connection conn = connections.open()) { return room(conn, email); }
    }

    public List<Payment> payments(String email) throws SQLException {
        email = normalizeEmail(email);
        if (email.isEmpty()) return new ArrayList<>();
        try (Connection conn = connections.open()) { return payments(conn, email); }
    }

    public List<Request> requests(String email) throws SQLException {
        email = normalizeEmail(email);
        if (email.isEmpty()) return new ArrayList<>();
        try (Connection conn = connections.open()) { return requests(conn, email); }
    }

    private Optional<Room> room(Connection conn, String email) throws SQLException {
        String sql = "SELECT r.room_number, r.description, r.monthly_rent, r.room_type, r.capacity FROM rooms r JOIN tenant_rooms t ON t.room_id = r.id WHERE t.user_email = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, email);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next() ? Optional.of(new Room(rs.getString(1), rs.getString(2), rs.getBigDecimal(3), rs.getString(4), rs.getInt(5))) : Optional.empty();
            }
        }
    }

    private List<Payment> payments(Connection conn, String email) throws SQLException {
        List<Payment> result = new ArrayList<>();
        try (PreparedStatement stmt = conn.prepareStatement("SELECT amount, paid_on, note FROM rent_payments WHERE user_email = ? ORDER BY paid_on DESC, id DESC")) {
            stmt.setString(1, email);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) result.add(new Payment(rs.getBigDecimal(1), rs.getDate(2).toLocalDate(), rs.getString(3)));
            }
        }
        return result;
    }

    private List<Request> requests(Connection conn, String email) throws SQLException {
        List<Request> result = new ArrayList<>();
        try (PreparedStatement stmt = conn.prepareStatement("SELECT description, status, priority, staff_note, created_at FROM maintenance_requests WHERE user_email = ? ORDER BY created_at DESC, id DESC")) {
            stmt.setString(1, email);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) result.add(new Request(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getTimestamp(5).toLocalDateTime()));
            }
        }
        return result;
    }


    /** Rooms that still have a free space, for a tenant who has not chosen one yet. */
    public List<RoomOption> availableRooms() throws SQLException {
        try (Connection conn = connections.open()) { return availableRooms(conn); }
    }

    private List<RoomOption> availableRooms(Connection conn) throws SQLException {
        String sql = "SELECT r.id, r.room_number, r.description, r.monthly_rent, r.room_type, r.capacity, COUNT(t.user_email) FROM rooms r "
                + "LEFT JOIN tenant_rooms t ON t.room_id = r.id "
                + "GROUP BY r.id, r.room_number, r.description, r.monthly_rent, r.room_type, r.capacity "
                + "HAVING COUNT(t.user_email) < r.capacity ORDER BY r.monthly_rent, LENGTH(r.room_number), r.room_number";
        List<RoomOption> result = new ArrayList<>();
        try (PreparedStatement stmt = conn.prepareStatement(sql); ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) result.add(new RoomOption(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4), rs.getString(5), rs.getInt(6), rs.getInt(7)));
        }
        return result;
    }

    /**
     * Lets a tenant who has no room take a free space in one. The capacity check and the assignment
     * happen in one transaction with the room locked, so the last space cannot be taken twice.
     * Changing rooms afterwards is up to a manager.
     */
    public void selectRoom(String email, long roomId) throws SQLException {
        String tenant = normalizeEmail(email);
        if (tenant.isEmpty()) throw new IllegalArgumentException("You must be logged in to choose a room.");
        try (Connection conn = connections.open()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement stmt = conn.prepareStatement("SELECT role FROM users WHERE email = ?")) {
                    stmt.setString(1, tenant);
                    try (ResultSet rs = stmt.executeQuery()) {
                        if (!rs.next() || AccountService.Role.fromDatabase(rs.getString(1)) != AccountService.Role.TENANT) {
                            throw new IllegalArgumentException("Only tenant accounts can choose a room.");
                        }
                    }
                }
                try (PreparedStatement stmt = conn.prepareStatement("SELECT 1 FROM tenant_rooms WHERE user_email = ?")) {
                    stmt.setString(1, tenant);
                    try (ResultSet rs = stmt.executeQuery()) {
                        if (rs.next()) throw new IllegalArgumentException("You already have a room. Ask your manager if you need to change it.");
                    }
                }
                String number = RoomAssignments.assign(conn, tenant, roomId, LocalDate.now());
                AuditLog.record(conn, tenant, "Room chosen", tenant + " chose room " + number + ".");
                conn.commit();
            } catch (Throwable t) {
                try { conn.rollback(); } catch (SQLException ignored) { }
                throw t;
            }
        }
    }

    private RentSummary rentSummary(Connection conn, String email, LocalDate today) throws SQLException {
        RentCharges.Balance b = RentCharges.balances(conn, today, email).getOrDefault(email, RentCharges.Balance.NONE);
        LocalDate movedIn = null;
        try (PreparedStatement stmt = conn.prepareStatement("SELECT moved_in_on FROM tenant_rooms WHERE user_email = ?")) {
            stmt.setString(1, email);
            try (ResultSet rs = stmt.executeQuery()) { if (rs.next()) movedIn = rs.getDate(1).toLocalDate(); }
        }
        return new RentSummary(b.due(), b.overdue(), b.credit(), movedIn);
    }

    public void submitRequest(String email, String description) throws SQLException { submitRequest(email, description, "Normal"); }

    public void submitRequest(String email, String description, String priority) throws SQLException {
        if (priority == null || !ManagerService.PRIORITIES.contains(priority)) throw new IllegalArgumentException("Choose Low, Normal or Urgent.");
        if (email == null) throw new IllegalArgumentException("You must be logged in to submit a maintenance request.");
        email = normalizeEmail(email);
        if (email.isEmpty()) throw new IllegalArgumentException("You must be logged in to submit a maintenance request.");
        if (description == null) throw new IllegalArgumentException("Enter a request of up to 1,000 characters.");
        String value = description.trim();
        if (value.isEmpty() || value.length() > 1000) throw new IllegalArgumentException("Enter a request of up to 1,000 characters.");
        try (Connection conn = connections.open(); PreparedStatement stmt = conn.prepareStatement("INSERT INTO maintenance_requests (user_email, description, priority) VALUES (?, ?, ?)")) {
            stmt.setString(1, email); stmt.setString(2, value); stmt.setString(3, priority); stmt.executeUpdate();
        }
    }

    private static String normalizeEmail(String email) {
        return AccountService.normalizeEmail(email);
    }
}
