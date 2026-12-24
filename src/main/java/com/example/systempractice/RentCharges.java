package com.example.systempractice;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Monthly rent. Each tenant in a room is charged once per month, from the month they moved in, at the
 * room's rent at the time (per room if private, per person if shared). Charges are stored, so changing
 * a rent or moving someone later never rewrites what was already charged. Rent is due on the 1st and is
 * overdue after the 5th; payments are applied to the oldest charge first.
 */
final class RentCharges {
    /** Days of grace: rent due on the 1st counts as overdue after the 5th. */
    static final int GRACE_DAYS = 5;
    private static final int MAX_MONTHS = 120;

    record Charge(LocalDate period, BigDecimal amount) { }

    record Balance(BigDecimal charged, BigDecimal paid, BigDecimal due, BigDecimal overdue, BigDecimal credit) {
        static final Balance NONE = new Balance(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    private RentCharges() { }

    /** Pure calculation: what is still owed, what is overdue, and any credit. */
    static Balance balance(List<Charge> charges, BigDecimal paid, LocalDate today) {
        List<Charge> ordered = new ArrayList<>(charges);
        ordered.sort(java.util.Comparator.comparing(Charge::period));
        BigDecimal remaining = paid;
        BigDecimal charged = BigDecimal.ZERO, due = BigDecimal.ZERO, overdue = BigDecimal.ZERO;
        for (Charge charge : ordered) {
            charged = charged.add(charge.amount());
            BigDecimal covered = remaining.min(charge.amount());
            remaining = remaining.subtract(covered);
            BigDecimal unpaid = charge.amount().subtract(covered);
            due = due.add(unpaid);
            if (unpaid.signum() > 0 && today.isAfter(charge.period().plusDays(GRACE_DAYS - 1))) overdue = overdue.add(unpaid);
        }
        return new Balance(charged, paid, due, overdue, remaining);
    }

    /** Creates any missing monthly charges for tenants who are currently in a room (all of them, or one email). */
    static void generate(Connection conn, LocalDate today, String onlyEmail) throws SQLException {
        LocalDate thisMonth = today.withDayOfMonth(1);
        Map<String, Set<LocalDate>> have = new HashMap<>();
        try (PreparedStatement stmt = conn.prepareStatement("SELECT user_email, period FROM rent_charges" + (onlyEmail == null ? "" : " WHERE user_email = ?"))) {
            if (onlyEmail != null) stmt.setString(1, onlyEmail);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) have.computeIfAbsent(rs.getString(1), k -> new HashSet<>()).add(rs.getDate(2).toLocalDate());
            }
        }
        String sql = "SELECT t.user_email, t.moved_in_on, r.monthly_rent, r.room_number FROM tenant_rooms t JOIN rooms r ON r.id = t.room_id"
                + (onlyEmail == null ? "" : " WHERE t.user_email = ?");
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            if (onlyEmail != null) stmt.setString(1, onlyEmail);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    String email = rs.getString(1);
                    LocalDate month = rs.getDate(2).toLocalDate().withDayOfMonth(1);
                    BigDecimal rent = rs.getBigDecimal(3);
                    String room = rs.getString(4);
                    LocalDate earliest = thisMonth.minusMonths(MAX_MONTHS - 1);
                    if (month.isBefore(earliest)) month = earliest;
                    Set<LocalDate> existing = have.getOrDefault(email, Set.of());
                    for (; !month.isAfter(thisMonth); month = month.plusMonths(1)) {
                        if (!existing.contains(month)) insert(conn, email, month, rent, room);
                    }
                }
            }
        }
    }

    private static void insert(Connection conn, String email, LocalDate period, BigDecimal amount, String room) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement("INSERT INTO rent_charges (user_email, period, amount, room_number) VALUES (?, ?, ?, ?)")) {
            stmt.setString(1, email); stmt.setDate(2, Date.valueOf(period)); stmt.setBigDecimal(3, amount); stmt.setString(4, room);
            stmt.executeUpdate();
        } catch (SQLException e) {
            // Another computer created the same charge a moment ago: the unique key stopped a double charge. Fine.
            if (e.getSQLState() == null || !e.getSQLState().startsWith("23")) throw e;
        }
    }

    /** Balance of every tenant who has ever been charged. */
    static Map<String, Balance> balances(Connection conn, LocalDate today, String onlyEmail) throws SQLException {
        Map<String, List<Charge>> charges = new HashMap<>();
        try (PreparedStatement stmt = conn.prepareStatement("SELECT user_email, period, amount FROM rent_charges" + (onlyEmail == null ? "" : " WHERE user_email = ?"))) {
            if (onlyEmail != null) stmt.setString(1, onlyEmail);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) charges.computeIfAbsent(rs.getString(1), k -> new ArrayList<>()).add(new Charge(rs.getDate(2).toLocalDate(), rs.getBigDecimal(3)));
            }
        }
        // Only payments received from the first charged month count, so older records do not turn into credit.
        Map<String, BigDecimal> paid = new HashMap<>();
        String sql = "SELECT p.user_email, SUM(p.amount) FROM rent_payments p WHERE p.paid_on >= "
                + "(SELECT MIN(c.period) FROM rent_charges c WHERE c.user_email = p.user_email)"
                + (onlyEmail == null ? "" : " AND p.user_email = ?") + " GROUP BY p.user_email";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            if (onlyEmail != null) stmt.setString(1, onlyEmail);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) paid.put(rs.getString(1), rs.getBigDecimal(2));
            }
        }
        Map<String, Balance> result = new HashMap<>();
        for (var entry : charges.entrySet()) {
            result.put(entry.getKey(), balance(entry.getValue(), paid.getOrDefault(entry.getKey(), BigDecimal.ZERO), today));
        }
        return result;
    }
}
