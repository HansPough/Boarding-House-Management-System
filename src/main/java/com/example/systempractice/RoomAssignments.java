package com.example.systempractice;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;

/** The one place that puts a tenant in a room, so tenants and staff obey the same capacity limit. */
final class RoomAssignments {
    private RoomAssignments() { }

    /** Returns the room number. Must run inside a transaction; the room row is locked until it ends. */
    static String assign(Connection conn, String tenantEmail, long roomId, LocalDate today) throws SQLException {
        String number;
        int capacity;
        // Locking the room stops two people from taking its last free space at the same time.
        try (PreparedStatement stmt = conn.prepareStatement("SELECT room_number, capacity FROM rooms WHERE id = ? FOR UPDATE")) {
            stmt.setLong(1, roomId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) throw new IllegalArgumentException("That room no longer exists.");
                number = rs.getString(1);
                capacity = rs.getInt(2);
            }
        }
        int others;
        try (PreparedStatement stmt = conn.prepareStatement("SELECT COUNT(*) FROM tenant_rooms WHERE room_id = ? AND user_email <> ?")) {
            stmt.setLong(1, roomId); stmt.setString(2, tenantEmail);
            try (ResultSet rs = stmt.executeQuery()) { rs.next(); others = rs.getInt(1); }
        }
        if (others >= capacity) throw new IllegalArgumentException("Room " + number + " is full.");

        boolean hasRoom;
        try (PreparedStatement stmt = conn.prepareStatement("SELECT 1 FROM tenant_rooms WHERE user_email = ?")) {
            stmt.setString(1, tenantEmail);
            try (ResultSet rs = stmt.executeQuery()) { hasRoom = rs.next(); }
        }
        // A move between rooms keeps the original move-in date; only a first placement sets it.
        String sql = hasRoom ? "UPDATE tenant_rooms SET room_id = ? WHERE user_email = ?" : "INSERT INTO tenant_rooms (room_id, user_email, moved_in_on) VALUES (?, ?, ?)";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setLong(1, roomId); stmt.setString(2, tenantEmail);
            if (!hasRoom) stmt.setDate(3, java.sql.Date.valueOf(today));
            stmt.executeUpdate();
        }
        return number;
    }
}
