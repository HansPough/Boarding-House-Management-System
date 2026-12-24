package com.example.systempractice;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;

/** Display formatting. All amounts are Philippine pesos. */
final class Formats {
    static final String CURRENCY_SYMBOL = "\u20b1"; // peso sign

    private Formats() { }

    static String money(BigDecimal amount) { return money(amount, Locale.getDefault()); }

    static String money(BigDecimal amount, Locale locale) {
        if (amount == null) return "-";
        NumberFormat format = NumberFormat.getNumberInstance(locale);
        format.setMinimumFractionDigits(2);
        format.setMaximumFractionDigits(2);
        return CURRENCY_SYMBOL + format.format(amount);
    }

    /**
     * Rent for a room: a private room (capacity 1) is rented as a whole, so the price is "per room";
     * a shared room is priced per person, so every tenant in it pays this amount.
     */
    static String rent(BigDecimal amount, int capacity) { return rent(amount, capacity, Locale.getDefault()); }

    static String rent(BigDecimal amount, int capacity, Locale locale) {
        return money(amount, locale) + (capacity > 1 ? " per person" : " per room");
    }

    /** Compact form for table cells. */
    static String rentShort(BigDecimal amount, int capacity) {
        return money(amount) + (capacity > 1 ? " / person" : " / room");
    }

    static String date(LocalDate date) { return date(date, Locale.getDefault()); }

    static String date(LocalDate date, Locale locale) {
        return date == null ? "-" : DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(date);
    }

    /** Parses what a person types ("2500", "2,500.50", "\u20b12500") into an amount with two decimals. */
    static BigDecimal parseAmount(String text) {
        String message = "Enter an amount, for example 2500 or 2500.50.";
        String cleaned = text == null ? "" : text.replace(CURRENCY_SYMBOL, "").replaceAll("(?i)php", "").replace(",", "").replaceAll("\\s", "");
        if (cleaned.isEmpty()) throw new IllegalArgumentException(message);
        BigDecimal value;
        try { value = new BigDecimal(cleaned); } catch (NumberFormatException e) { throw new IllegalArgumentException(message); }
        if (value.stripTrailingZeros().scale() > 2) throw new IllegalArgumentException("Use at most 2 decimal places.");
        return value.setScale(2);
    }
}
