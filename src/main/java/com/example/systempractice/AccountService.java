package com.example.systempractice;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Optional;

public class AccountService {
    @FunctionalInterface public interface ConnectionFactory { Connection open() throws SQLException; }
    private final ConnectionFactory connections;
    public AccountService(ConnectionFactory connections) { this.connections = connections; }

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

    /** Returns the account's role when the email and password are correct, otherwise empty. */
    public Optional<Role> authenticate(String email, String password) throws SQLException {
        if (email == null || password == null) return Optional.empty();
        email = normalizeEmail(email);
        if (email.isEmpty()) return Optional.empty();
        try (Connection conn = connections.open(); PreparedStatement stmt = conn.prepareStatement("SELECT password, role FROM users WHERE email = ?")) {
            stmt.setString(1, email);
            String stored;
            Role role;
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                stored = rs.getString("password");
                role = Role.fromDatabase(rs.getString("role"));
            }
            if (!PasswordHasher.verifyPassword(password, stored)) return Optional.empty();
            if (PasswordHasher.needsUpgrade(stored)) {
                // Best effort: the password is already verified, so a failed or raced upgrade
                // must not lock out a valid login. The old hash is simply upgraded next time.
                try (PreparedStatement update = conn.prepareStatement("UPDATE users SET password = ? WHERE email = ? AND password = ?")) {
                    update.setString(1, PasswordHasher.hashPassword(password)); update.setString(2, email); update.setString(3, stored);
                    update.executeUpdate();
                } catch (SQLException ignored) {
                }
            }
            return Optional.of(role);
        }
    }

    public static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }
}
