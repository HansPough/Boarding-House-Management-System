package com.example.systempractice;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;

public class AccountService {
    @FunctionalInterface public interface ConnectionFactory { Connection open() throws SQLException; }
    /** After this many wrong passwords in a row an account is locked for {@link #LOCK_TIME}. */
    public static final int MAX_FAILED_LOGINS = 5;
    public static final Duration LOCK_TIME = Duration.ofMinutes(15);

    private final ConnectionFactory connections;
    private final Clock clock;
    public AccountService(ConnectionFactory connections) { this(connections, Clock.systemDefaultZone()); }
    public AccountService(ConnectionFactory connections, Clock clock) { this.connections = connections; this.clock = clock; }

    public enum LoginStatus { OK, WRONG, LOCKED, DISABLED }
    public record LoginResult(LoginStatus status, Role role, boolean mustChangePassword, LocalDateTime lockedUntil) {
        static LoginResult of(LoginStatus status) { return new LoginResult(status, null, false, null); }
        public boolean ok() { return status == LoginStatus.OK; }
    }
    public enum PasswordChangeResult { CHANGED, WRONG_CURRENT, INVALID_NEW, SAME_AS_OLD }

    public enum Role {
        TENANT, STAFF, MANAGER, ADMIN;
        /** Anything unrecognised is treated as a tenant, so unknown values get the least access. */
        static Role fromDatabase(String value) {
            if (value == null) return TENANT;
            return switch (value.trim().toLowerCase(Locale.ROOT)) {
                case "admin" -> ADMIN;
                case "manager" -> MANAGER;
                case "staff" -> STAFF;
                default -> TENANT;
            };
        }
        String toDatabase() { return name().toLowerCase(Locale.ROOT); }
        public boolean isStaff() { return this != TENANT; }
    }

    static boolean isValidEmail(String normalizedEmail) {
        return normalizedEmail != null && normalizedEmail.length() <= 254 && normalizedEmail.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    }

    public enum SignupResult { CREATED, INVALID_EMAIL, INVALID_USERNAME, INVALID_PASSWORD, USERNAME_TAKEN, EMAIL_TAKEN }

    public SignupResult signup(String email, String username, String password) throws SQLException {
        if (email == null) return SignupResult.INVALID_EMAIL;
        if (username == null) return SignupResult.INVALID_USERNAME;
        if (password == null) return SignupResult.INVALID_PASSWORD;
        email = normalizeEmail(email);
        username = username.trim();
        if (email.length() > 254 || !email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) return SignupResult.INVALID_EMAIL;
        if (username.isEmpty() || username.length() > 100) return SignupResult.INVALID_USERNAME;
        if (password.length() < 8 || password.length() > 256) return SignupResult.INVALID_PASSWORD;
        try (Connection conn = connections.open()) {
            SignupResult existing = existingAccount(conn, email, username);
            if (existing != null) return existing;
            try (PreparedStatement stmt = conn.prepareStatement("INSERT INTO users (email, username, password) VALUES (?, ?, ?)")) {
                stmt.setString(1, email); stmt.setString(2, username); stmt.setString(3, PasswordHasher.hashPassword(password));
                stmt.executeUpdate();
                return SignupResult.CREATED;
            } catch (SQLException e) {
                if (e.getSQLState() != null && e.getSQLState().startsWith("23")) {
                    existing = existingAccount(conn, email, username);
                    if (existing != null) return existing;
                }
                throw e;
            }
        }
    }

    private SignupResult existingAccount(Connection conn, String email, String username) throws SQLException {
        if (exists(conn, "SELECT 1 FROM users WHERE email = ?", email)) return SignupResult.EMAIL_TAKEN;
        if (exists(conn, "SELECT 1 FROM users WHERE username = ?", username)) return SignupResult.USERNAME_TAKEN;
        return null;
    }

    private boolean exists(Connection conn, String query, String value) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(query)) {
            stmt.setString(1, value);
            try (ResultSet rs = stmt.executeQuery()) { return rs.next(); }
        }
    }

    public boolean login(String email, String password) throws SQLException {
        return authenticate(email, password).isPresent();
    }

    /** Returns the account's role when the email and password are correct and the account may sign in. */
    public Optional<Role> authenticate(String email, String password) throws SQLException {
        LoginResult result = attempt(email, password);
        return result.ok() ? Optional.of(result.role()) : Optional.empty();
    }

    /**
     * Checks a login. Wrong passwords are counted: after {@link #MAX_FAILED_LOGINS} in a row the account is
     * locked for {@link #LOCK_TIME}. A locked account is refused without even checking the password.
     */
    public LoginResult attempt(String email, String password) throws SQLException {
        if (email == null || password == null) return LoginResult.of(LoginStatus.WRONG);
        email = normalizeEmail(email);
        if (email.isEmpty()) return LoginResult.of(LoginStatus.WRONG);
        try (Connection conn = connections.open()) {
            String stored;
            Role role;
            boolean active, mustChange;
            int failed;
            LocalDateTime lockedUntil;
            try (PreparedStatement stmt = conn.prepareStatement("SELECT password, role, active, must_change_password, failed_logins, locked_until FROM users WHERE email = ?")) {
                stmt.setString(1, email);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (!rs.next()) return LoginResult.of(LoginStatus.WRONG);
                    stored = rs.getString("password");
                    role = Role.fromDatabase(rs.getString("role"));
                    active = rs.getBoolean("active");
                    mustChange = rs.getBoolean("must_change_password");
                    failed = rs.getInt("failed_logins");
                    Timestamp ts = rs.getTimestamp("locked_until");
                    lockedUntil = ts == null ? null : ts.toLocalDateTime();
                }
            }
            LocalDateTime now = LocalDateTime.now(clock);
            if (lockedUntil != null && lockedUntil.isAfter(now)) return new LoginResult(LoginStatus.LOCKED, null, false, lockedUntil);

            if (!PasswordHasher.verifyPassword(password, stored)) {
                failed++;
                if (failed >= MAX_FAILED_LOGINS) {
                    LocalDateTime until = now.plus(LOCK_TIME);
                    trySetLoginState(conn, email, 0, until);
                    return new LoginResult(LoginStatus.LOCKED, null, false, until);
                }
                trySetLoginState(conn, email, failed, null);
                return LoginResult.of(LoginStatus.WRONG);
            }
            if (failed != 0 || lockedUntil != null) trySetLoginState(conn, email, 0, null);
            if (!active) return LoginResult.of(LoginStatus.DISABLED);
            if (PasswordHasher.needsUpgrade(stored)) {
                // Best effort: the password is already verified, so a failed or raced upgrade
                // must not lock out a valid login. The old hash is simply upgraded next time.
                try (PreparedStatement update = conn.prepareStatement("UPDATE users SET password = ? WHERE email = ? AND password = ?")) {
                    update.setString(1, PasswordHasher.hashPassword(password)); update.setString(2, email); update.setString(3, stored);
                    update.executeUpdate();
                } catch (SQLException ignored) {
                }
            }
            return new LoginResult(LoginStatus.OK, role, mustChange, null);
        }
    }

    /** Best effort: if the counter cannot be saved (for example no UPDATE permission) the login result is unchanged. */
    private static void trySetLoginState(Connection conn, String email, int failed, LocalDateTime lockedUntil) {
        try { setLoginState(conn, email, failed, lockedUntil); } catch (SQLException ignored) { }
    }

    private static void setLoginState(Connection conn, String email, int failed, LocalDateTime lockedUntil) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement("UPDATE users SET failed_logins = ?, locked_until = ? WHERE email = ?")) {
            stmt.setInt(1, failed);
            stmt.setTimestamp(2, lockedUntil == null ? null : Timestamp.valueOf(lockedUntil));
            stmt.setString(3, email);
            stmt.executeUpdate();
        }
    }

    static boolean isValidPassword(String password) { return password != null && password.length() >= 8 && password.length() <= 256; }

    /** Changes the password after checking the current one. Also ends a "must change password" requirement. */
    public PasswordChangeResult changePassword(String email, String currentPassword, String newPassword) throws SQLException {
        email = normalizeEmail(email);
        if (!isValidPassword(newPassword)) return PasswordChangeResult.INVALID_NEW;
        if (currentPassword == null) return PasswordChangeResult.WRONG_CURRENT;
        try (Connection conn = connections.open()) {
            conn.setAutoCommit(false);
            try {
                String stored;
                try (PreparedStatement stmt = conn.prepareStatement("SELECT password FROM users WHERE email = ?")) {
                    stmt.setString(1, email);
                    try (ResultSet rs = stmt.executeQuery()) {
                        if (!rs.next()) return PasswordChangeResult.WRONG_CURRENT;
                        stored = rs.getString(1);
                    }
                }
                if (!PasswordHasher.verifyPassword(currentPassword, stored)) return PasswordChangeResult.WRONG_CURRENT;
                if (newPassword.equals(currentPassword)) return PasswordChangeResult.SAME_AS_OLD;
                try (PreparedStatement stmt = conn.prepareStatement("UPDATE users SET password = ?, must_change_password = FALSE WHERE email = ?")) {
                    stmt.setString(1, PasswordHasher.hashPassword(newPassword)); stmt.setString(2, email);
                    stmt.executeUpdate();
                }
                AuditLog.record(conn, email, "Password changed", email + " changed their own password.");
                conn.commit();
                return PasswordChangeResult.CHANGED;
            } catch (Throwable t) {
                try { conn.rollback(); } catch (SQLException ignored) { }
                throw t;
            }
        }
    }

    public static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }
}
