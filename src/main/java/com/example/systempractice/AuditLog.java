package com.example.systempractice;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

/** Writes one line of history. Always called on the same connection (and transaction) as the change. */
final class AuditLog {
    private AuditLog() { }

    static void record(Connection conn, String actorEmail, String action, String details) throws SQLException {
        String text = details == null ? "" : details;
        if (text.length() > 500) text = text.substring(0, 497) + "...";
        try (PreparedStatement stmt = conn.prepareStatement("INSERT INTO audit_log (actor_email, action, details) VALUES (?, ?, ?)")) {
            stmt.setString(1, actorEmail);
            stmt.setString(2, action);
            stmt.setString(3, text);
            stmt.executeUpdate();
        }
    }
}
