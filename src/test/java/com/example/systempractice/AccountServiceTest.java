package com.example.systempractice;

import static org.junit.jupiter.api.Assertions.*;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AccountServiceTest {
    private static final String URL = "jdbc:h2:mem:accounts;MODE=MySQL;DB_CLOSE_DELAY=-1";
    private final AccountService accounts = new AccountService(() -> DriverManager.getConnection(URL));

    @BeforeEach void setup() throws Exception {
        try (Connection conn = DriverManager.getConnection(URL)) {
            conn.createStatement().execute("DROP TABLE IF EXISTS users");
            conn.createStatement().execute("CREATE TABLE users (email VARCHAR(254) NOT NULL UNIQUE, username VARCHAR(100) NOT NULL UNIQUE, password VARCHAR(255) NOT NULL, role VARCHAR(20) NOT NULL DEFAULT 'tenant', permissions VARCHAR(255) NOT NULL DEFAULT '')");
        }
    }

    @Test void signupAndLogin() throws Exception {
        assertEquals(AccountService.SignupResult.CREATED, accounts.signup(" user@example.com ", " user ", "password123"));
        assertTrue(accounts.login("user@example.com", "password123"));
        assertFalse(accounts.login("user@example.com", "wrongpassword"));
        assertFalse(accounts.login("missing@example.com", "password123"));
        assertEquals(AccountService.SignupResult.EMAIL_TAKEN, accounts.signup("user@example.com", "other", "password123"));
        assertEquals(AccountService.SignupResult.USERNAME_TAKEN, accounts.signup("other@example.com", "user", "password123"));
        try (Connection conn = DriverManager.getConnection(URL); ResultSet rs = conn.createStatement().executeQuery("SELECT password FROM users")) {
            assertTrue(rs.next()); assertTrue(rs.getString(1).startsWith("pbkdf2-sha256$"));
        }
    }

    @Test void validatesBeforeDatabaseAccess() throws Exception {
        assertEquals(AccountService.SignupResult.INVALID_EMAIL, accounts.signup("@", "user", "password123"));
        assertEquals(AccountService.SignupResult.INVALID_USERNAME, accounts.signup("user@example.com", "  ", "password123"));
        assertEquals(AccountService.SignupResult.INVALID_PASSWORD, accounts.signup("user@example.com", "user", ""));
        assertFalse(accounts.login(null, "password123"));
        assertFalse(accounts.login("missing@example.com", null));
    }

    @Test void emailIsCaseInsensitive() throws Exception {
        assertEquals(AccountService.SignupResult.CREATED, accounts.signup(" Tenant@Example.COM ", "tenant", "password123"));
        assertTrue(accounts.login("tenant@example.com", "password123"));
        assertTrue(accounts.login(" TENANT@example.com ", "password123"));
        assertEquals(AccountService.SignupResult.EMAIL_TAKEN, accounts.signup("tenant@example.com", "other", "password123"));
    }

    @Test void oldPasswordsAreUpgradedOnlyAfterSuccessfulLogin() throws Exception {
        String legacy = "5e884898da28047151d0e56f8dc6292773603d0d6aabbdd62a11ef721d1542d8";
        try (Connection conn = DriverManager.getConnection(URL); PreparedStatement stmt = conn.prepareStatement("INSERT INTO users (email, username, password) VALUES (?, ?, ?)")) {
            stmt.setString(1, "legacy@example.com"); stmt.setString(2, "legacy"); stmt.setString(3, legacy); stmt.executeUpdate();
        }
        assertFalse(accounts.login("legacy@example.com", "wrong"));
        try (Connection conn = DriverManager.getConnection(URL); ResultSet rs = conn.createStatement().executeQuery("SELECT password FROM users")) {
            assertTrue(rs.next()); assertEquals(legacy, rs.getString(1));
        }
        assertTrue(accounts.login("legacy@example.com", "password"));
        try (Connection conn = DriverManager.getConnection(URL); ResultSet rs = conn.createStatement().executeQuery("SELECT password FROM users")) {
            assertTrue(rs.next()); assertTrue(rs.getString(1).startsWith("pbkdf2-sha256$"));
        }
        assertTrue(accounts.login("legacy@example.com", "password"));
    }

    @Test void saltedHashesAndMalformedValues() {
        String one = PasswordHasher.hashPassword("secret");
        String two = PasswordHasher.hashPassword("secret");
        assertNotEquals(one, two);
        assertTrue(PasswordHasher.verifyPassword("secret", one));
        assertFalse(PasswordHasher.verifyPassword("incorrect", one));
        assertFalse(PasswordHasher.verifyPassword("secret", "pbkdf2-sha256$999999999$bad$bad"));
    }

    @Test void validLoginSucceedsEvenWhenThePasswordUpgradeFails() throws Exception {
        String legacy = "5e884898da28047151d0e56f8dc6292773603d0d6aabbdd62a11ef721d1542d8"; // "password"
        try (Connection conn = DriverManager.getConnection(URL); PreparedStatement stmt = conn.prepareStatement("INSERT INTO users (email, username, password) VALUES (?, ?, ?)")) {
            stmt.setString(1, "legacy@example.com"); stmt.setString(2, "legacy"); stmt.setString(3, legacy); stmt.executeUpdate();
        }
        // Simulates a database account without UPDATE permission (or a concurrent login that upgraded first).
        AccountService readOnly = new AccountService(() -> (Connection) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] { Connection.class }, new java.lang.reflect.InvocationHandler() {
                    final Connection real = DriverManager.getConnection(URL);
                    @Override public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) throws Throwable {
                        if (method.getName().equals("prepareStatement") && ((String) args[0]).startsWith("UPDATE")) {
                            throw new java.sql.SQLException("UPDATE denied", "42000", 1142);
                        }
                        try { return method.invoke(real, args); } catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
                    }
                }));
        assertTrue(readOnly.login("legacy@example.com", "password"));
        assertFalse(readOnly.login("legacy@example.com", "wrong"));
    }

    @Test void authenticateReturnsTheAccountRole() throws Exception {
        assertEquals(AccountService.SignupResult.CREATED, accounts.signup("tenant@example.com", "tenant", "password123"));
        assertEquals(AccountService.SignupResult.CREATED, accounts.signup("boss@example.com", "boss", "password123"));
        assertEquals(AccountService.SignupResult.CREATED, accounts.signup("odd@example.com", "odd", "password123"));
        try (Connection conn = DriverManager.getConnection(URL)) {
            conn.createStatement().execute("UPDATE users SET role = 'manager' WHERE email = 'boss@example.com'");
            conn.createStatement().execute("UPDATE users SET role = 'something-else' WHERE email = 'odd@example.com'");
        }
        assertEquals(AccountService.Role.TENANT, accounts.authenticate("tenant@example.com", "password123").orElseThrow());
        assertEquals(AccountService.Role.MANAGER, accounts.authenticate(" BOSS@example.com ", "password123").orElseThrow());
        // anything unrecognised gets the least access
        assertEquals(AccountService.Role.TENANT, accounts.authenticate("odd@example.com", "password123").orElseThrow());
        assertTrue(accounts.authenticate("boss@example.com", "wrong-password").isEmpty());
        assertTrue(accounts.authenticate("missing@example.com", "password123").isEmpty());
    }

    @Test void signupAlwaysCreatesATenant() throws Exception {
        accounts.signup("new@example.com", "newbie", "password123");
        try (Connection conn = DriverManager.getConnection(URL); ResultSet rs = conn.createStatement().executeQuery("SELECT role FROM users")) {
            assertTrue(rs.next());
            assertEquals("tenant", rs.getString(1));
        }
    }

    @Test void allFourRolesAreRecognisedAndUnknownOnesAreTenants() {
        assertEquals(AccountService.Role.ADMIN, AccountService.Role.fromDatabase(" Admin "));
        assertEquals(AccountService.Role.MANAGER, AccountService.Role.fromDatabase("manager"));
        assertEquals(AccountService.Role.STAFF, AccountService.Role.fromDatabase("STAFF"));
        assertEquals(AccountService.Role.TENANT, AccountService.Role.fromDatabase("tenant"));
        assertEquals(AccountService.Role.TENANT, AccountService.Role.fromDatabase("superuser"));
        assertEquals(AccountService.Role.TENANT, AccountService.Role.fromDatabase(null));
        assertTrue(AccountService.Role.STAFF.isStaff());
        assertFalse(AccountService.Role.TENANT.isStaff());
    }

    @Test void permissionsParseLeniently() {
        assertEquals(java.util.EnumSet.of(Permission.ROOMS, Permission.HISTORY), Permission.parse(" rooms , HISTORY,bogus,, "));
        assertTrue(Permission.parse(null).isEmpty());
        assertEquals("ROOMS,PAYMENTS", Permission.toCsv(java.util.EnumSet.of(Permission.PAYMENTS, Permission.ROOMS)));
        assertEquals(java.util.EnumSet.allOf(Permission.class), Access.of(AccountService.Role.MANAGER, "").permissions());
        assertTrue(Access.of(AccountService.Role.TENANT, "ROOMS").permissions().isEmpty());
        assertEquals(java.util.EnumSet.of(Permission.ROOMS), Access.of(AccountService.Role.STAFF, "ROOMS").permissions());
    }
}
