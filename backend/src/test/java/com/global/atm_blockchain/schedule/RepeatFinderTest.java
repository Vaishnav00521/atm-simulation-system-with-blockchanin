package com.global.atm_blockchain.schedule;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** What counts as a habit, and the near misses that do not. */
class RepeatFinderTest {

    private static final YearMonth NOW = YearMonth.of(2026, 12);

    private static RepeatFinder.Payment pay(String to, String amount, int year, int month, int day) {
        return new RepeatFinder.Payment(to, new BigDecimal(amount), LocalDate.of(year, month, day));
    }

    private static List<RepeatFinder.Suggestion> find(RepeatFinder.Payment... payments) {
        return RepeatFinder.find(List.of(payments), NOW);
    }

    @Test
    void threeMonthsRunningToTheSamePersonIsAHabit() {
        var found = find(pay("meera", "1500", 2026, 9, 5), pay("meera", "1500", 2026, 10, 5),
                pay("meera", "1500", 2026, 11, 6));

        assertEquals(1, found.size());
        assertEquals("meera", found.get(0).recipient());
        assertEquals(0, new BigDecimal("1500").compareTo(found.get(0).amount()));
        assertEquals(5, found.get(0).dayOfMonth());
        assertEquals("0 0 9 5 * *", found.get(0).cronExpression());
    }

    @Test
    void thisMonthsPaymentCountsOnceItIsMade() {
        var found = find(pay("meera", "1500", 2026, 10, 5), pay("meera", "1500", 2026, 11, 5),
                pay("meera", "1500", 2026, 12, 4));

        assertEquals(1, found.size());
    }

    @Test
    void twoMonthsIsNotEnough() {
        assertEquals(List.of(), find(pay("meera", "1500", 2026, 10, 5), pay("meera", "1500", 2026, 11, 5)));
    }

    @Test
    void aMissingMonthBreaksTheRun() {
        assertEquals(List.of(), find(pay("meera", "1500", 2026, 8, 5), pay("meera", "1500", 2026, 10, 5),
                pay("meera", "1500", 2026, 11, 5)));
    }

    @Test
    void anOldRunThatStoppedIsNotOffered() {
        assertEquals(List.of(), find(pay("meera", "1500", 2026, 6, 5), pay("meera", "1500", 2026, 7, 5),
                pay("meera", "1500", 2026, 8, 5)));
    }

    @Test
    void twoPaymentsInOneMonthIsNotAMonthlyHabit() {
        assertEquals(List.of(), find(pay("meera", "1500", 2026, 9, 5), pay("meera", "1500", 2026, 10, 5),
                pay("meera", "1500", 2026, 11, 5), pay("meera", "200", 2026, 11, 20)));
    }

    @Test
    void anAmountThatMovedByMoreThanATenthIsNotTheSame() {
        assertEquals(List.of(), find(pay("meera", "1000", 2026, 9, 5), pay("meera", "1000", 2026, 10, 5),
                pay("meera", "1101", 2026, 11, 5)));
        assertEquals(1, find(pay("meera", "1000", 2026, 9, 5), pay("meera", "1050", 2026, 10, 5),
                pay("meera", "1100", 2026, 11, 5)).size());
    }

    @Test
    void aDayThatMovedByMoreThanThreeIsNotTheSameDay() {
        assertEquals(List.of(), find(pay("meera", "1500", 2026, 9, 1), pay("meera", "1500", 2026, 10, 15),
                pay("meera", "1500", 2026, 11, 28)));
        assertEquals(1, find(pay("meera", "1500", 2026, 9, 5), pay("meera", "1500", 2026, 10, 8),
                pay("meera", "1500", 2026, 11, 6)).size());
    }

    @Test
    void threeDifferentPeopleOnePerMonthIsNotAHabit() {
        assertEquals(List.of(), find(pay("meera", "1500", 2026, 9, 5), pay("asha", "1500", 2026, 10, 5),
                pay("bo", "1500", 2026, 11, 5)));
    }

    @Test
    void namesThatDifferOnlyInCapitalsAreOnePerson() {
        assertEquals(1, find(pay("Meera", "1500", 2026, 9, 5), pay("meera", "1500", 2026, 10, 5),
                pay("MEERA", "1500", 2026, 11, 5)).size());
    }

    @Test
    void theSuggestedDayNeverFallsOnAMissingDate() {
        var found = find(pay("meera", "1500", 2026, 9, 30), pay("meera", "1500", 2026, 10, 31),
                pay("meera", "1500", 2026, 11, 30));

        assertEquals(1, found.size());
        assertEquals(28, found.get(0).dayOfMonth());
    }

    @Test
    void severalHabitsAreOfferedInNameOrder() {
        var found = find(pay("zed", "100", 2026, 9, 1), pay("zed", "100", 2026, 10, 1), pay("zed", "100", 2026, 11, 1),
                pay("amy", "250", 2026, 9, 10), pay("amy", "250", 2026, 10, 10), pay("amy", "250", 2026, 11, 10));

        assertEquals(List.of("amy", "zed"), found.stream().map(RepeatFinder.Suggestion::recipient).toList());
    }

    @Test
    void nothingGivesNothing() {
        assertEquals(List.of(), RepeatFinder.find(List.of(), NOW));
    }
}
