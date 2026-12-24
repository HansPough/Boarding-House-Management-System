package com.example.systempractice;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class FormatsTest {
    @Test void moneyAlwaysShowsTwoDecimalsWithGrouping() {
        assertEquals("\u20b12,500.00", Formats.money(new BigDecimal("2500"), Locale.US));
        assertEquals("\u20b11,250.50", Formats.money(new BigDecimal("1250.5"), Locale.US));
        assertEquals("\u20b10.00", Formats.money(BigDecimal.ZERO, Locale.US));
        assertEquals("-", Formats.money(null, Locale.US));
    }

    @Test void datesAreReadable() {
        assertEquals("Dec 1, 2026", Formats.date(LocalDate.of(2026, 12, 1), Locale.US));
        assertEquals("-", Formats.date(null, Locale.US));
    }

    @Test void typedAmountsAreParsedAndNormalised() {
        assertEquals(new BigDecimal("2500.00"), Formats.parseAmount("2500"));
        assertEquals(new BigDecimal("2500.50"), Formats.parseAmount(" \u20b12,500.5 "));
        assertEquals(new BigDecimal("1000.00"), Formats.parseAmount("PHP 1,000"));
        assertEquals(new BigDecimal("12.30"), Formats.parseAmount("12.300"));
    }

    @Test void badAmountsAreRejectedWithAHelpfulMessage() {
        for (String bad : new String[] { null, "", "   ", "abc", "12.345", "NaN", "1,2,x" }) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Formats.parseAmount(bad), String.valueOf(bad));
            assertFalse(e.getMessage().isBlank());
        }
    }

    @Test void rentIsPerRoomWhenPrivateAndPerPersonWhenShared() {
        assertEquals("\u20b12,500.00 per room", Formats.rent(new BigDecimal("2500"), 1, Locale.US));
        assertEquals("\u20b1900.00 per person", Formats.rent(new BigDecimal("900"), 2, Locale.US));
        assertEquals("\u20b1900.00 per person", Formats.rent(new BigDecimal("900"), 6, Locale.US));
    }
}
