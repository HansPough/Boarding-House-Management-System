package com.example.systempractice;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class RentChargesTest {
    private static RentCharges.Charge charge(int month, String amount) { return new RentCharges.Charge(LocalDate.of(2026, month, 1), new BigDecimal(amount)); }
    private static void assertMoney(String expected, BigDecimal actual) { assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual); }

    @Test void paymentsAreAppliedToTheOldestChargeFirst() {
        var b = RentCharges.balance(List.of(charge(10, "1000"), charge(11, "1000"), charge(12, "1000")), new BigDecimal("1500"), LocalDate.of(2026, 12, 20));
        assertMoney("3000", b.charged());
        assertMoney("1500", b.due());
        assertMoney("1500", b.overdue()); // half of November and all of December are past the 5th
        assertMoney("0", b.credit());
    }

    @Test void rentIsOverdueOnlyAfterTheFifth() {
        var charges = List.of(charge(12, "2500"));
        assertMoney("0", RentCharges.balance(charges, BigDecimal.ZERO, LocalDate.of(2026, 12, 1)).overdue());
        assertMoney("0", RentCharges.balance(charges, BigDecimal.ZERO, LocalDate.of(2026, 12, 5)).overdue());
        assertMoney("2500", RentCharges.balance(charges, BigDecimal.ZERO, LocalDate.of(2026, 12, 6)).overdue());
        assertMoney("2500", RentCharges.balance(charges, BigDecimal.ZERO, LocalDate.of(2026, 12, 6)).due()); // due all along
    }

    @Test void overpayingIsCreditAndPayingInFullClearsEverything() {
        var charges = List.of(charge(11, "1000"), charge(12, "1000"));
        var credit = RentCharges.balance(charges, new BigDecimal("2500"), LocalDate.of(2026, 12, 20));
        assertMoney("0", credit.due());
        assertMoney("0", credit.overdue());
        assertMoney("500", credit.credit());
        var exact = RentCharges.balance(charges, new BigDecimal("2000"), LocalDate.of(2026, 12, 20));
        assertMoney("0", exact.due());
        assertMoney("0", exact.credit());
    }

    @Test void chargeOrderDoesNotMatterAndNoChargesMeansNothingDue() {
        var shuffled = RentCharges.balance(List.of(charge(12, "1000"), charge(10, "1000")), new BigDecimal("1000"), LocalDate.of(2026, 12, 20));
        assertMoney("1000", shuffled.due()); // October was paid, December is not
        assertMoney("0", RentCharges.balance(List.of(), BigDecimal.ZERO, LocalDate.of(2026, 12, 20)).due());
    }
}
