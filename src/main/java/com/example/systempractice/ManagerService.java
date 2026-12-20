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
import java.util.Set;

/**
 * Everything staff, managers and admins can do. Every operation re-reads the signed-in account's
 * role and permissions from the database, runs in one transaction, and writes an audit line in that
 * same transaction. As the README says, the desktop app talks to the database directly, so this
 * protects the screens, not the database from someone who holds its credentials.
 */
public class ManagerService {
    public static final List<String> STATUSES = List.of("Open", "In Progress", "Resolved", "Closed");
    public static final List<String> ROOM_TYPES = List.of("Standard", "Premium");
    public static final int MAX_CAPACITY = 20;
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("99999999.99");
    private static final int MAX_ROWS_SHOWN = 500;

    public static class AccessDeniedException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        public AccessDeniedException(String message) { super(message); }
        public AccessDeniedException() { this("You do not have permission to do that."); }
    }

    public record TenantRow(String email, String username, String roomNumber) { }
    public record RoomRow(long id, String number, String description, BigDecimal monthlyRent, String roomType, int capacity, int occupants) {
        public String kind() { return capacity > 1 ? "Shared" : "Private"; }
        public int freeSpaces() { return Math.max(0, capacity - occupants); }
    }
    public record PaymentRow(long id, String email, BigDecimal amount, LocalDate paidOn, String note) { }
    public record RequestRow(long id, String email, String roomNumber, String description, String status, LocalDateTime createdAt) { }
    public record HistoryRow(long id, LocalDateTime when, String actor, String action, String details) { }
    public record AccountRow(String email, String username, AccountService.Role role, String permissions, String roomNumber) { }
    /** Sections the account may not see come back empty. */
    public record Overview(Access access, List<TenantRow> tenants, List<RoomRow> rooms, List<PaymentRow> payments,
                           List<RequestRow> requests, List<HistoryRow> history, List<AccountRow> accounts,
                           BigDecimal collectedThisMonth) { }

    @FunctionalInterface private interface Work<T> { T run(Connection conn, Access access) throws SQLException; }

    private final AccountService.ConnectionFactory connections;
    private final String actor;

    public ManagerService(AccountService.ConnectionFactory connections, String actorEmail) {
        this.connections = connections;
        this.actor = AccountService.normalizeEmail(actorEmail);
    }

    // ---------- reading ----------

    public Access access() throws SQLException { return withAccess(null, (conn, access) -> access); }

    public Overview overview() throws SQLException { return overview(LocalDate.now()); }

    public Overview overview(LocalDate today) throws SQLException {
        return withAccess(null, (conn, a) -> new Overview(a,
                a.has(Permission.TENANTS) || a.has(Permission.PAYMENTS) ? tenants(conn) : List.of(),
                a.has(Permission.ROOMS) || a.has(Permission.TENANTS) ? rooms(conn) : List.of(),
                a.has(Permission.PAYMENTS) ? payments(conn) : List.of(),
                a.has(Permission.REQUESTS) ? requests(conn) : List.of(),
                a.has(Permission.HISTORY) ? history(conn) : List.of(),
                a.isAdmin() ? accounts(conn) : List.of(),
                a.has(Permission.PAYMENTS) ? monthTotal(conn, today) : BigDecimal.ZERO));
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
        String sql = "SELECT r.id, r.room_number, r.description, r.monthly_rent, r.room_type, r.capacity, COUNT(t.user_email) FROM rooms r "
                + "LEFT JOIN tenant_rooms t ON t.room_id = r.id "
                + "GROUP BY r.id, r.room_number, r.description, r.monthly_rent, r.room_type, r.capacity ORDER BY LENGTH(r.room_number), r.room_number";
        List<RoomRow> result = new ArrayList<>();
        try (PreparedStatement stmt = conn.prepareStatement(sql); ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) result.add(new RoomRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4), rs.getString(5), rs.getInt(6), rs.getInt(7)));
        }
        return result;
    }

    private List<PaymentRow> payments(Connection conn) throws SQLException {
        String sql = "SELECT id, user_email, amount, paid_on, note FROM rent_payments ORDER BY paid_on DESC, id DESC LIMIT " + MAX_ROWS_SHOWN;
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

    private List<HistoryRow> history(Connection conn) throws SQLException {
        String sql = "SELECT id, occurred_at, actor_email, action, details FROM audit_log ORDER BY occurred_at DESC, id DESC LIMIT " + MAX_ROWS_SHOWN;
        List<HistoryRow> result = new ArrayList<>();
        try (PreparedStatement stmt = conn.prepareStatement(sql); ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) result.add(new HistoryRow(rs.getLong(1), rs.getTimestamp(2).toLocalDateTime(), rs.getString(3), rs.getString(4), rs.getString(5)));
        }
        return result;
    }

    /** Everyone with an account: tenants with their room, staff with their permissions. */
    private List<AccountRow> accounts(Connection conn) throws SQLException {
        String sql = "SELECT u.email, u.username, u.role, u.permissions, r.room_number FROM users u "
                + "LEFT JOIN tenant_rooms t ON t.user_email = u.email LEFT JOIN rooms r ON r.id = t.room_id "
                + "ORDER BY CASE u.role WHEN 'admin' THEN 0 WHEN 'manager' THEN 1 WHEN 'staff' THEN 2 ELSE 3 END, u.email";
        List<AccountRow> result = new ArrayList<>();
        try (PreparedStatement stmt = conn.prepareStatement(sql); ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) result.add(new AccountRow(rs.getString(1), rs.getString(2), AccountService.Role.fromDatabase(rs.getString(3)), rs.getString(4), rs.getString(5)));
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

    // ---------- rooms (ROOMS) ----------

    public void addRoom(String number, String description, BigDecimal monthlyRent, String roomType, int capacity) throws SQLException {
        String n = requireText(number, 50, "Enter a room number of up to 50 characters.");
        String d = optionalText(description, 500, "The description can be up to 500 characters.");
        BigDecimal rent = requireMoney(monthlyRent, true, "Enter the monthly rent.");
        String type = requireType(roomType);
        requireCapacity(capacity);
        withAccess(Permission.ROOMS, (conn, a) -> {
            requireRoomNumberFree(conn, n, -1);
            try (PreparedStatement stmt = conn.prepareStatement("INSERT INTO rooms (room_number, description, monthly_rent, room_type, capacity) VALUES (?, ?, ?, ?, ?)")) {
                stmt.setString(1, n); stmt.setString(2, d); stmt.setBigDecimal(3, rent); stmt.setString(4, type); stmt.setInt(5, capacity);
                stmt.executeUpdate();
            } catch (SQLException e) { throw duplicateAware(e, n); }
            AuditLog.record(conn, actor, "Room added", "Room " + n + ": " + type + ", " + describeCapacity(capacity) + ", " + Formats.money(rent) + " per month.");
            return null;
        });
    }

    public void updateRoom(long id, String number, String description, BigDecimal monthlyRent, String roomType, int capacity) throws SQLException {
        String n = requireText(number, 50, "Enter a room number of up to 50 characters.");
        String d = optionalText(description, 500, "The description can be up to 500 characters.");
        BigDecimal rent = requireMoney(monthlyRent, true, "Enter the monthly rent.");
        String type = requireType(roomType);
        requireCapacity(capacity);
        withAccess(Permission.ROOMS, (conn, a) -> {
            String oldNumber = roomNumber(conn, id);
            int occupants = count(conn, "SELECT COUNT(*) FROM tenant_rooms WHERE room_id = ?", id);
            if (capacity < occupants) {
                throw new IllegalArgumentException("Room " + oldNumber + " has " + occupants + " tenant" + (occupants == 1 ? "" : "s")
                        + ", so its capacity cannot be lower than " + occupants + ". Move someone out first.");
            }
            requireRoomNumberFree(conn, n, id);
            try (PreparedStatement stmt = conn.prepareStatement("UPDATE rooms SET room_number = ?, description = ?, monthly_rent = ?, room_type = ?, capacity = ? WHERE id = ?")) {
                stmt.setString(1, n); stmt.setString(2, d); stmt.setBigDecimal(3, rent); stmt.setString(4, type); stmt.setInt(5, capacity); stmt.setLong(6, id);
                stmt.executeUpdate();
            } catch (SQLException e) { throw duplicateAware(e, n); }
            AuditLog.record(conn, actor, "Room updated", "Room " + oldNumber + (oldNumber.equals(n) ? "" : " (now " + n + ")") + ": " + type + ", "
                    + describeCapacity(capacity) + ", " + Formats.money(rent) + " per month.");
            return null;
        });
    }

    public void deleteRoom(long id) throws SQLException {
        withAccess(Permission.ROOMS, (conn, a) -> {
            String number = roomNumber(conn, id);
            if (count(conn, "SELECT COUNT(*) FROM tenant_rooms WHERE room_id = ?", id) > 0) {
                throw new IllegalArgumentException("Remove the tenants from this room before deleting it.");
            }
            try (PreparedStatement stmt = conn.prepareStatement("DELETE FROM rooms WHERE id = ?")) {
                stmt.setLong(1, id);
                stmt.executeUpdate();
            }
            AuditLog.record(conn, actor, "Room deleted", "Room " + number + ".");
            return null;
        });
    }

    // ---------- tenants (TENANTS) ----------

    public void assignRoom(String tenantEmail, long roomId) throws SQLException {
        String tenant = AccountService.normalizeEmail(tenantEmail);
        withAccess(Permission.TENANTS, (conn, a) -> {
            requireTenant(conn, tenant);
            String number = RoomAssignments.assign(conn, tenant, roomId);
            AuditLog.record(conn, actor, "Room assigned", tenant + " placed in room " + number + ".");
            return null;
        });
    }

    public void unassignRoom(String tenantEmail) throws SQLException {
        String tenant = AccountService.normalizeEmail(tenantEmail);
        withAccess(Permission.TENANTS, (conn, a) -> {
            requireTenant(conn, tenant);
            String number = null;
            try (PreparedStatement stmt = conn.prepareStatement("SELECT r.room_number FROM tenant_rooms t JOIN rooms r ON r.id = t.room_id WHERE t.user_email = ?")) {
                stmt.setString(1, tenant);
                try (ResultSet rs = stmt.executeQuery()) { if (rs.next()) number = rs.getString(1); }
            }
            try (PreparedStatement stmt = conn.prepareStatement("DELETE FROM tenant_rooms WHERE user_email = ?")) {
                stmt.setString(1, tenant);
                stmt.executeUpdate();
            }
            if (number != null) AuditLog.record(conn, actor, "Room removed", tenant + " removed from room " + number + ".");
            return null;
        });
    }

    // ---------- payments (PAYMENTS) ----------

    public void recordPayment(String tenantEmail, BigDecimal amount, LocalDate paidOn, String note) throws SQLException {
        String tenant = AccountService.normalizeEmail(tenantEmail);
        if (tenant.isEmpty()) throw new IllegalArgumentException("Choose a tenant.");
        BigDecimal value = requireMoney(amount, false, "Enter the amount paid.");
        if (paidOn == null) throw new IllegalArgumentException("Choose the date the payment was received.");
        String n = optionalText(note, 500, "The note can be up to 500 characters.");
        withAccess(Permission.PAYMENTS, (conn, a) -> {
            requireTenant(conn, tenant);
            try (PreparedStatement stmt = conn.prepareStatement("INSERT INTO rent_payments (user_email, amount, paid_on, note) VALUES (?, ?, ?, ?)")) {
                stmt.setString(1, tenant); stmt.setBigDecimal(2, value); stmt.setDate(3, java.sql.Date.valueOf(paidOn)); stmt.setString(4, n);
                stmt.executeUpdate();
            }
            AuditLog.record(conn, actor, "Payment recorded", Formats.money(value) + " from " + tenant + " received on " + paidOn + ".");
            return null;
        });
    }

    public void deletePayment(long id) throws SQLException {
        withAccess(Permission.PAYMENTS, (conn, a) -> {
            String summary;
            try (PreparedStatement stmt = conn.prepareStatement("SELECT user_email, amount, paid_on FROM rent_payments WHERE id = ?")) {
                stmt.setLong(1, id);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (!rs.next()) throw new IllegalArgumentException("That payment no longer exists.");
                    summary = Formats.money(rs.getBigDecimal(2)) + " from " + rs.getString(1) + " received on " + rs.getDate(3).toLocalDate() + ".";
                }
            }
            try (PreparedStatement stmt = conn.prepareStatement("DELETE FROM rent_payments WHERE id = ?")) {
                stmt.setLong(1, id);
                stmt.executeUpdate();
            }
            AuditLog.record(conn, actor, "Payment deleted", summary);
            return null;
        });
    }

    // ---------- maintenance (REQUESTS) ----------

    public void setRequestStatus(long id, String status) throws SQLException {
        if (status == null || !STATUSES.contains(status)) throw new IllegalArgumentException("Choose a valid status.");
        withAccess(Permission.REQUESTS, (conn, a) -> {
            String tenant, old;
            try (PreparedStatement stmt = conn.prepareStatement("SELECT user_email, status FROM maintenance_requests WHERE id = ?")) {
                stmt.setLong(1, id);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (!rs.next()) throw new IllegalArgumentException("That request no longer exists.");
                    tenant = rs.getString(1); old = rs.getString(2);
                }
            }
            try (PreparedStatement stmt = conn.prepareStatement("UPDATE maintenance_requests SET status = ? WHERE id = ?")) {
                stmt.setString(1, status); stmt.setLong(2, id);
                stmt.executeUpdate();
            }
            AuditLog.record(conn, actor, "Request status changed", "Request #" + id + " from " + tenant + ": " + old + " to " + status + ".");
            return null;
        });
    }

    // ---------- accounts (admin only) ----------

    /** Creates a staff or manager account directly, with a temporary password the person should change. */
    public void createStaffAccount(String email, String username, String password, AccountService.Role role, Set<Permission> permissions) throws SQLException {
        String e = AccountService.normalizeEmail(email);
        if (!AccountService.isValidEmail(e)) throw new IllegalArgumentException("Enter a valid email address.");
        String u = username == null ? "" : username.trim();
        if (u.isEmpty() || u.length() > 100) throw new IllegalArgumentException("Enter a username of 1 to 100 characters.");
        if (password == null || password.length() < 8 || password.length() > 256) throw new IllegalArgumentException("Password must be 8 to 256 characters.");
        requireAssignableRole(role);
        if (role == AccountService.Role.TENANT) throw new IllegalArgumentException("Tenants register themselves. Choose staff or manager.");
        String stored = role == AccountService.Role.STAFF ? Permission.toCsv(permissions) : "";
        if (role == AccountService.Role.STAFF && stored.isEmpty()) throw new IllegalArgumentException("Choose at least one permission for a staff account.");
        String hash = PasswordHasher.hashPassword(password);
        withAdmin((conn, a) -> {
            if (exists(conn, "SELECT 1 FROM users WHERE email = ?", e)) throw new IllegalArgumentException("That email is already registered.");
            if (exists(conn, "SELECT 1 FROM users WHERE username = ?", u)) throw new IllegalArgumentException("That username is already taken.");
            try (PreparedStatement stmt = conn.prepareStatement("INSERT INTO users (email, username, password, role, permissions) VALUES (?, ?, ?, ?, ?)")) {
                stmt.setString(1, e); stmt.setString(2, u); stmt.setString(3, hash); stmt.setString(4, role.toDatabase()); stmt.setString(5, stored);
                stmt.executeUpdate();
            }
            AuditLog.record(conn, actor, "Account created", e + " as " + describeAccess(role, stored) + ".");
            return null;
        });
    }

    /** Changes an existing account to tenant, staff or manager. Admins are never changed here, nor is your own account. */
    public void setAccountAccess(String email, AccountService.Role role, Set<Permission> permissions) throws SQLException {
        String target = AccountService.normalizeEmail(email);
        if (target.isEmpty()) throw new IllegalArgumentException("Choose an account.");
        requireAssignableRole(role);
        String stored = role == AccountService.Role.STAFF ? Permission.toCsv(permissions) : "";
        if (role == AccountService.Role.STAFF && stored.isEmpty()) throw new IllegalArgumentException("Choose at least one permission for a staff account.");
        withAdmin((conn, a) -> {
            if (target.equals(actor)) throw new IllegalArgumentException("You cannot change your own access.");
            AccountService.Role current;
            try (PreparedStatement stmt = conn.prepareStatement("SELECT role FROM users WHERE email = ?")) {
                stmt.setString(1, target);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (!rs.next()) throw new IllegalArgumentException("That account no longer exists.");
                    current = AccountService.Role.fromDatabase(rs.getString(1));
                }
            }
            if (current == AccountService.Role.ADMIN) throw new IllegalArgumentException("Administrator accounts cannot be changed here.");
            try (PreparedStatement stmt = conn.prepareStatement("UPDATE users SET role = ?, permissions = ? WHERE email = ?")) {
                stmt.setString(1, role.toDatabase()); stmt.setString(2, stored); stmt.setString(3, target);
                stmt.executeUpdate();
            }
            AuditLog.record(conn, actor, "Access changed", target + ": " + describeAccess(current, null) + " to " + describeAccess(role, stored) + ".");
            return null;
        });
    }

    // ---------- helpers ----------

    private <T> T withAdmin(Work<T> work) throws SQLException {
        return withAccess(null, (conn, a) -> {
            if (!a.isAdmin()) throw new AccessDeniedException("Only an administrator can do that.");
            return work.run(conn, a);
        });
    }

    /** Checks the account's current role and permission, then runs the work in a single transaction. */
    private <T> T withAccess(Permission required, Work<T> work) throws SQLException {
        try (Connection conn = connections.open()) {
            conn.setAutoCommit(false);
            try {
                Access access = loadAccess(conn);
                if (!access.isStaff()) throw new AccessDeniedException("Staff access is required for this action.");
                if (required != null && !access.has(required)) {
                    throw new AccessDeniedException("Your account does not have permission to " + required.label().toLowerCase() + ".");
                }
                T result = work.run(conn, access);
                conn.commit();
                return result;
            } catch (Throwable t) {
                try { conn.rollback(); } catch (SQLException ignored) { }
                throw t;
            }
        }
    }

    private Access loadAccess(Connection conn) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement("SELECT role, permissions FROM users WHERE email = ?")) {
            stmt.setString(1, actor);
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) return Access.of(AccountService.Role.TENANT, "");
                return Access.of(AccountService.Role.fromDatabase(rs.getString(1)), rs.getString(2));
            }
        }
    }

    private static String describeAccess(AccountService.Role role, String permissions) {
        if (role != AccountService.Role.STAFF) return role.name().toLowerCase();
        return permissions == null ? "staff" : "staff (" + permissions.toLowerCase().replace(",", ", ") + ")";
    }

    private static String describeCapacity(int capacity) {
        return capacity == 1 ? "private (1 person)" : "shared (up to " + capacity + " people)";
    }

    private static void requireAssignableRole(AccountService.Role role) {
        if (role == null || role == AccountService.Role.ADMIN) {
            throw new IllegalArgumentException("Choose tenant, staff or manager. Administrators are set up in the database.");
        }
    }

    private static String requireType(String type) {
        if (type == null || !ROOM_TYPES.contains(type)) throw new IllegalArgumentException("Choose Standard or Premium.");
        return type;
    }

    private static void requireCapacity(int capacity) {
        if (capacity < 1 || capacity > MAX_CAPACITY) throw new IllegalArgumentException("Capacity must be between 1 and " + MAX_CAPACITY + " people.");
    }

    private static int count(Connection conn, String sql, Object value) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setObject(1, value);
            try (ResultSet rs = stmt.executeQuery()) { rs.next(); return rs.getInt(1); }
        }
    }

    private static boolean exists(Connection conn, String sql, Object value) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setObject(1, value);
            try (ResultSet rs = stmt.executeQuery()) { return rs.next(); }
        }
    }

    private static String roomNumber(Connection conn, long id) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement("SELECT room_number FROM rooms WHERE id = ?")) {
            stmt.setLong(1, id);
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) throw new IllegalArgumentException("That room no longer exists.");
                return rs.getString(1);
            }
        }
    }

    private static void requireTenant(Connection conn, String email) throws SQLException {
        if (!exists(conn, "SELECT 1 FROM users WHERE email = ? AND role = 'tenant'", email)) {
            throw new IllegalArgumentException("That tenant account no longer exists.");
        }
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
