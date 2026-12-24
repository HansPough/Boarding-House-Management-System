package com.example.systempractice;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class CsvTest {
    @Test void cellsAreQuotedOnlyWhenNeeded() {
        assertEquals("plain", Csv.cell("plain"));
        assertEquals("\"a,b\"", Csv.cell("a,b"));
        assertEquals("\"say \"\"hi\"\"\"", Csv.cell("say \"hi\""));
        assertEquals("\"two\nlines\"", Csv.cell("two\nlines"));
        assertEquals("", Csv.cell(null));
    }

    @Test void textThatWouldRunAsAFormulaInASpreadsheetIsDefused() {
        assertEquals("'=HYPERLINK(\"http://evil\")".replace("\"", "\"\"").replaceFirst("^", "\"").concat("\""), Csv.cell("=HYPERLINK(\"http://evil\")"));
        assertEquals("'+1+1", Csv.cell("+1+1"));
        assertEquals("'@SUM(A1)", Csv.cell("@SUM(A1)"));
        assertEquals("'-2+3", Csv.cell("-2+3"));
        assertEquals("a=b", Csv.cell("a=b")); // only a leading character matters
    }

    @Test void balancesAndPaymentsExportWithPlainNumbers() {
        var tenants = List.of(
                new ManagerService.TenantRow("one@example.com", "one", "101", new BigDecimal("2500"), LocalDate.of(2026, 10, 15), new BigDecimal("5000"), new BigDecimal("2500")),
                new ManagerService.TenantRow("two@example.com", "Two, Jr.", null, null, null, BigDecimal.ZERO, BigDecimal.ZERO));
        String[] lines = Csv.balances(tenants).split("\r\n");
        assertEquals("Email,Username,Room,Move-in date,Monthly rent (PHP),Balance due (PHP),Overdue (PHP)", lines[0]);
        assertEquals("one@example.com,one,101,2026-10-15,2500.00,5000.00,2500.00", lines[1]);
        assertEquals("two@example.com,\"Two, Jr.\",,,,0.00,0.00", lines[2]);

        var payments = List.of(new ManagerService.PaymentRow(1, "one@example.com", new BigDecimal("1250.5"), LocalDate.of(2026, 12, 1), "=cmd|' /C calc'!A0"));
        String[] p = Csv.payments(payments).split("\r\n");
        assertEquals("Date received,Tenant,Amount (PHP),Note", p[0]);
        assertTrue(p[1].startsWith("2026-12-01,one@example.com,1250.50,'=cmd"));
    }
}
