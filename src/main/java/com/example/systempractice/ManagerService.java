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

/**
 * Everything a manager can do. Every operation re-checks in the database that the signed-in
 * account has the manager role. As the README says, the desktop app talks to the database
 * directly, so this protects the screens, not the database from someone holding its credentials.
 */
public class ManagerService {
    public static final List<String> STATUSES = List.of("Open", "In Progress", "Resolved", "Closed");
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("99999999.99");
    private static final int MAX_PAYMENTS_SHOWN = 500;

    public static class AccessDeniedException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        public AccessDeniedException() { super("Manager access is required for this action."); }
    }

    public record TenantRow(String email, String username, String roomNumber) { }
    public record RoomRow(long id, String number, String description, BigDecimal monthlyRent, int occupants) { }
    public record PaymentRow(long id, String email, BigDecimal amount, LocalDate paidOn, String note) { }
    public record RequestRow(long id, String email, String roomNumber, String description, String status, LocalDateTime createdAt) { }
    public record Overview(List<TenantRow> tenants, List<RoomRow> rooms, List<PaymentRow> payments,
                           List<RequestRow> requests, BigDecimal collectedThisMonth) { }

    @FunctionalInterface private interface Work<T> { T run(Connection conn) throws SQLException; }

    private final AccountService.ConnectionFactory connections;
    private final String managerEmail;

    public ManagerService(AccountService.ConnectionFactory connections, String managerEmail) {
        this.connections = connections;
        this.managerEmail = AccountService.normalizeEmail(managerEmail);
    }

    // ---------- reading ----------

    public Overview overview() throws SQLException { return overview(LocalDate.now()); }

    public Overview overview(LocalDate today) throws SQLException {
        return withManager(conn -> new Overview(tenants(conn), rooms(conn), payments(conn), requests(conn), monthTotal(conn, today)));
    }

    private List<TenantRow> tenants(Connection conn) throws SQLException {
        String sql = "SELECT u.email, u.username, r.room_number FROM users u "
                + "LEFT JOIN tenant_rooms t ON t.user_email = u.email LEFT JOIN rooms r ON r.id = t.room_id "
                + "WHERE u.role = 'tenant' ORDER BY u.email";
        List<TenantRow> result = new ArrayList<>();
        try (PreparedStatement stmt = conn.prepareStatement(sql); ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) result.add(new TenantRow(rs.getString(1), rs.getString(2), rs.getString(3)));
        }
        return result;
    }

    private List<RoomRow> rooms(Connection conn) throws SQLException {
        String sql = "SELECT r.id, r.room_number, r.description, r.monthly_rent, COUNT(t.user_email) FROM rooms r "
                + "LEFT JOIN tenant_rooms t ON t.room_id = r.id "
                + "GROUP BY r.id, r.room_number, r.description, r.monthly_rent ORDER BY LENGTH(r.room_number), r.room_number";
        List<RoomRow> result = new ArrayList<>();
        try (PreparedStatement stmt = conn.prepareStatement(sql); ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) result.add(new RoomRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4), rs.getInt(5)));
        }
        return result;
    }

    private List<PaymentRow> payments(Connection conn) throws SQLException {
        String sql = "SELECT id, user_email, amount, paid_on, note FROM rent_payments ORDER BY paid_on DESC, id DESC LIMIT " + MAX_PAYMENTS_SHOWN;
        List<PaymentRow> result = new ArrayList<>();
        try (PreparedStatement stmt = conn.prepareStatement(sql); ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) result.add(new PaymentRow(rs.getLong(1), rs.getString(2), rs.getBigDecimal(3), rs.getDate(4).toLocalDate(), rs.getString(5)));
        }
        return result;
    }

    /** Open requests first, then in progress, then finished ones; newest first within each group. */
    private List<RequestRow> requests(Connection conn) throws SQLException {
        String sql = "SELECT m.id, m.user_email, r.room_number, m.description, m.status, m.created_at FROM maintenance_requests m "
                + "LEFT JOIN tenant_rooms t ON t.user_email = m.user_email LEFT JOIN rooms r ON r.id = t.room_id "
                + "ORDER BY CASE m.status WHEN 'Open' THEN 0 WHEN 'In Progress' THEN 1 ELSE 2 END, m.created_at DESC, m.id DESC";
        List<RequestRow> result = new ArrayList<>();
        try (PreparedStatement stmt = conn.prepareStatement(sql); ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) result.add(new RequestRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getTimestamp(6).toLocalDateTime()));
        }
        return result;
    }

    private BigDecimal monthTotal(Connection conn, LocalDate today) throws SQLException {
        LocalDate first = today.withDayOfMonth(1);
        try (PreparedStatement stmt = conn.prepareStatement("SELECT COALESCE(SUM(amount), 0) FROM rent_payments WHERE paid_on >= ? AND paid_on < ?")) {
            stmt.setDate(1, java.sql.Date.valueOf(first));
            stmt.setDate(2, java.sql.Date.valueOf(first.plusMonths(1)));
            try (ResultSet rs = stmt.executeQuery()) { rs.next(); return rs.getBigDecimal(1); }
        }
    }

    // ---------- rooms ----------

    public void addRoom(String number, String description, BigDecimal monthlyRent) throws SQLException {
        String n = requireText(number, 50, "Enter a room number of up to 50 characters.");
        String d = optionalText(description, 500, "The description can be up to 500 characters.");
        BigDecimal rent = requireMoney(monthlyRent, true, "Enter the monthly rent.");
        withManager(conn -> {
            requireRoomNumberFree(conn, n, -1);
            try (PreparedStatement stmt = conn.prepareStatement("INSERT INTO rooms (room_number, description, monthly_rent) VALUES (?, ?, ?)")) {
                stmt.setString(1, n); stmt.setString(2, d); stmt.setBigDecimal(3, rent);
                stmt.executeUpdate();
            } catch (SQLException e) { throw duplicateAware(e, n); }
            return null;
        });
    }

    public void updateRoom(long id, String number, String description, BigDecimal monthlyRent) throws SQLException {
        String n = requireText(number, 50, "Enter a room number of up to 50 characters.");
        String d = optionalText(description, 500, "The description can be up to 500 characters.");
        BigDecimal rent = requireMoney(monthlyRent, true, "Enter the monthly rent.");
        withManager(conn -> {
            requireExists(conn, "SELECT 1 FROM rooms WHERE id = ?", id, "That room no longer exists.");
            requireRoomNumberFree(conn, n, id);
            try (PreparedStatement stmt = conn.prepareStatement("UPDATE rooms SET room_number = ?, description = ?, monthly_rent = ? WHERE id = ?")) {
                stmt.setString(1, n); stmt.setString(2, d); stmt.setBigDecimal(3, rent); stmt.setLong(4, id);
                stmt.executeUpdate();
            } catch (SQLException e) { throw duplicateAware(e, n); }
            return null;
        });
    }

    public void deleteRoom(long id) throws SQLException {
        withManager(conn -> {
            requireExists(conn, "SELECT 1 FROM rooms WHERE id = ?", id, "That room no longer exists.");
            if (exists(conn, "SELECT 1 FROM tenant_rooms WHERE room_id = ?", id)) {
                throw new IllegalArgumentException("Remove the tenants from this room before deleting it.");
            }
            try (PreparedStatement stmt = conn.prepareStatement("DELETE FROM rooms WHERE id = ?")) {
                stmt.setLong(1, id);
                stmt.executeUpdate();
            }
            return null;
        });
    }

    // ---------- tenants ----------

    public void assignRoom(String tenantEmail, long roomId) throws SQLException {
        String tenant = AccountService.normalizeEmail(tenantEmail);
        withManager(conn -> {
            requireTenant(conn, tenant);
            requireExists(conn, "SELECT 1 FROM rooms WHERE id = ?", roomId, "That room no longer exists.");
            boolean hasRoom = exists(conn, "SELECT 1 FROM tenant_rooms WHERE user_email = ?", tenant);
            String sql = hasRoom ? "UPDATE tenant_rooms SET room_id = ? WHERE user_email = ?" : "INSERT INTO tenant_rooms (room_id, user_email) VALUES (?, ?)";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setLong(1, roomId); stmt.setString(2, tenant);
                stmt.executeUpdate();
            }
            return null;
        });
    }

    public void unassignRoom(String tenantEmail) throws SQLException {
        String tenant = AccountService.normalizeEmail(tenantEmail);
        withManager(conn -> {
            requireTenant(conn, tenant);
            try (PreparedStatement stmt = conn.prepareStatement("DELETE FROM tenant_rooms WHERE user_email = ?")) {
                stmt.setString(1, tenant);
                stmt.executeUpdate();
            }
            return null;
        });
    }

    // ---------- payments ----------

    public void recordPayment(String tenantEmail, BigDecimal amount, LocalDate paidOn, String note) throws SQLException {
        String tenant = AccountService.normalizeEmail(tenantEmail);
        if (tenant.isEmpty()) throw new IllegalArgumentException("Choose a tenant.");
        BigDecimal value = requireMoney(amount, false, "Enter the amount paid.");
        if (paidOn == null) throw new IllegalArgumentException("Choose the date the payment was received.");
        String n = optionalText(note, 500, "The note can be up to 500 characters.");
        withManager(conn -> {
            requireTenant(conn, tenant);
            try (PreparedStatement stmt = conn.prepareStatement("INSERT INTO rent_payments (user_email, amount, paid_on, note) VALUES (?, ?, ?, ?)")) {
                stmt.setString(1, tenant); stmt.setBigDecimal(2, value); stmt.setDate(3, java.sql.Date.valueOf(paidOn)); stmt.setString(4, n);
                stmt.executeUpdate();
            }
            return null;
        });
    }

    public void deletePayment(long id) throws SQLException {
        withManager(conn -> {
            requireExists(conn, "SELECT 1 FROM rent_payments WHERE id = ?", id, "That payment no longer exists.");
            try (PreparedStatement stmt = conn.prepareStatement("DELETE FROM rent_payments WHERE id = ?")) {
                stmt.setLong(1, id);
                stmt.executeUpdate();
            }
            return null;
        });
    }

    // ---------- maintenance ----------

    public void setRequestStatus(long id, String status) throws SQLException {
        if (status == null || !STATUSES.contains(status)) throw new IllegalArgumentException("Choose a valid status.");
        withManager(conn -> {
            requireExists(conn, "SELECT 1 FROM maintenance_requests WHERE id = ?", id, "That request no longer exists.");
            try (PreparedStatement stmt = conn.prepareStatement("UPDATE maintenance_requests SET status = ? WHERE id = ?")) {
                stmt.setString(1, status); stmt.setLong(2, id);
                stmt.executeUpdate();
            }
            return null;
        });
    }

    // ---------- helpers ----------

    private <T> T withManager(Work<T> work) throws SQLException {
        try (Connection conn = connections.open()) {
            try (PreparedStatement stmt = conn.prepareStatement("SELECT role FROM users WHERE email = ?")) {
                stmt.setString(1, managerEmail);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (!rs.next() || AccountService.Role.fromDatabase(rs.getString(1)) != AccountService.Role.MANAGER) {
                        throw new AccessDeniedException();
                    }
                }
            }
            return work.run(conn);
        }
    }

    private static boolean exists(Connection conn, String sql, Object value) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setObject(1, value);
            try (ResultSet rs = stmt.executeQuery()) { return rs.next(); }
        }
    }

    private static void requireExists(Connection conn, String sql, Object value, String message) throws SQLException {
        if (!exists(conn, sql, value)) throw new IllegalArgumentException(message);
    }

    private static void requireTenant(Connection conn, String email) throws SQLException {
        requireExists(conn, "SELECT 1 FROM users WHERE email = ? AND role = 'tenant'", email, "That tenant account no longer exists.");
    }

    private static void requireRoomNumberFree(Connection conn, String number, long exceptId) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement("SELECT 1 FROM rooms WHERE room_number = ? AND id <> ?")) {
            stmt.setString(1, number); stmt.setLong(2, exceptId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) throw new IllegalArgumentException("Room " + number + " already exists.");
            }
        }
    }

    private static SQLException duplicateAware(SQLException e, String number) {
        if (e.getSQLState() != null && e.getSQLState().startsWith("23")) {
            throw new IllegalArgumentException("Room " + number + " already exists.");
        }
        return e;
    }

    private static String requireText(String value, int max, String message) {
        String text = value == null ? "" : value.trim();
        if (text.isEmpty() || text.length() > max) throw new IllegalArgumentException(message);
        return text;
    }

    private static String optionalText(String value, int max, String message) {
        String text = value == null ? "" : value.trim();
        if (text.length() > max) throw new IllegalArgumentException(message);
        return text;
    }

    private static BigDecimal requireMoney(BigDecimal value, boolean allowZero, String message) {
        if (value == null) throw new IllegalArgumentException(message);
        if (value.signum() < 0 || (!allowZero && value.signum() == 0)) {
            throw new IllegalArgumentException(allowZero ? "The rent cannot be negative." : "The amount must be greater than zero.");
        }
        if (value.compareTo(MAX_AMOUNT) > 0) throw new IllegalArgumentException("That amount is too large.");
        if (value.stripTrailingZeros().scale() > 2) throw new IllegalArgumentException("Use at most 2 decimal places.");
        return value.setScale(2);
    }
}
