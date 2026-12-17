package com.example.systempractice;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;

class DbErrorsTest {
    private static String msg(String state, int code) {
        return DbErrors.describe(new SQLException("raw driver text", state, code), "log in");
    }

    @Test void connectionFailuresAreReportedAsUnreachable() {
        // Connector/J reports a dead or unreachable server as SQLState 08S01.
        assertTrue(msg("08S01", 0).contains("not reachable"));
        assertTrue(msg("08001", 0).contains("not reachable"));
    }

    @Test void commonSetupProblemsGetSpecificAdvice() {
        assertTrue(msg("28000", 1045).contains("user or password"));
        assertTrue(msg("42000", 1049).contains("database does not exist"));
        assertTrue(msg("42S02", 1146).contains("tables are missing"));
        assertTrue(msg("42S22", 1054).contains("out of date"));
        assertTrue(msg("42000", 1142).contains("permission"));
    }

    @Test void missingConfigurationAndOtherErrors() {
        assertTrue(DbErrors.describe(new database_server.NotConfiguredException("x"), "log in").contains("BOARDING_DB_USER"));
        assertEquals("Enter a request.", DbErrors.describe(new IllegalArgumentException("Enter a request."), "submit"));
        assertTrue(DbErrors.describe(new IllegalStateException("boom"), "log in").contains("unexpected error"));
        // A null message or state must not throw.
        assertTrue(DbErrors.describe(new SQLException((String) null), "log in").startsWith("Unable to log in"));
    }

    @Test void unknownDatabaseErrorsAreTruncated() {
        String text = DbErrors.describe(new SQLException("x".repeat(500), "HY000", 1), "log in");
        assertTrue(text.length() < 260);
    }
}
