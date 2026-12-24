package com.example.systempractice;

import java.math.BigDecimal;
import java.util.List;

/** Builds CSV text for the exports. Opens correctly in Excel and Google Sheets. */
final class Csv {
    private Csv() { }

    /**
     * Quotes a cell when needed. A text cell that starts with = + - or @ would be run as a formula by a
     * spreadsheet (a tenant could type that in a request or note), so it is prefixed with an apostrophe.
     */
    static String cell(String value) {
        String text = value == null ? "" : value;
        if (!text.isEmpty() && "=+-@".indexOf(text.charAt(0)) >= 0) text = "'" + text;
        if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            text = "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

    static String row(List<String> cells) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cells.size(); i++) { if (i > 0) sb.append(','); sb.append(cell(cells.get(i))); }
        return sb.append("\r\n").toString();
    }

    private static String number(BigDecimal value) { return value == null ? "" : value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(); }

    static String balances(List<ManagerService.TenantRow> tenants) {
        StringBuilder sb = new StringBuilder(row(List.of("Email", "Username", "Room", "Move-in date", "Monthly rent (PHP)", "Balance due (PHP)", "Overdue (PHP)")));
        for (var t : tenants) {
            sb.append(row(List.of(t.email(), t.username(), t.roomNumber() == null ? "" : t.roomNumber(),
                    t.movedInOn() == null ? "" : t.movedInOn().toString(), number(t.monthlyRent()), number(t.due()), number(t.overdue()))));
        }
        return sb.toString();
    }

    static String payments(List<ManagerService.PaymentRow> payments) {
        StringBuilder sb = new StringBuilder(row(List.of("Date received", "Tenant", "Amount (PHP)", "Note")));
        for (var p : payments) sb.append(row(List.of(p.paidOn().toString(), p.email(), number(p.amount()), p.note() == null ? "" : p.note())));
        return sb.toString();
    }
}
