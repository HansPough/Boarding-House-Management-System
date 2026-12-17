package com.example.systempractice;

import java.sql.SQLException;

/** Turns database failures into messages a person can act on. */
final class DbErrors {
    private DbErrors() { }

    static String describe(Throwable error, String action) {
        String prefix = "Unable to " + action + ": ";
        if (error instanceof IllegalArgumentException && error.getMessage() != null) return error.getMessage();
        if (error instanceof ManagerService.AccessDeniedException) return error.getMessage();
        if (error instanceof database_server.NotConfiguredException) {
            return prefix + "database settings are missing. Set BOARDING_DB_USER and BOARDING_DB_PASSWORD (see the README).";
        }
        if (error instanceof SQLException e) {
            String state = e.getSQLState() == null ? "" : e.getSQLState();
            int code = e.getErrorCode();
            if (state.startsWith("08")) return prefix + "MySQL is not reachable. Check that the server is running and BOARDING_DB_URL is correct.";
            if ("28000".equals(state) || code == 1045) return prefix + "the configured MySQL user or password is incorrect.";
            if (code == 1049) return prefix + "the database does not exist. Run db/schema.sql first.";
            if ("42S02".equals(state) || code == 1146) return prefix + "required tables are missing. Run db/schema.sql and db/tenant-features.sql.";
            if ("42S22".equals(state) || code == 1054) return prefix + "the tables are out of date. Re-run or upgrade the SQL scripts in db/.";
            if ("42000".equals(state) || code == 1044 || code == 1142 || code == 1143) return prefix + "the configured MySQL user lacks the required permission.";
            String detail = e.getMessage() == null ? "" : e.getMessage().strip();
            if (detail.length() > 160) detail = detail.substring(0, 160) + "...";
            return prefix + "database error" + (detail.isEmpty() ? "." : " (" + detail + ").");
        }
        return prefix + "unexpected error.";
    }
}
