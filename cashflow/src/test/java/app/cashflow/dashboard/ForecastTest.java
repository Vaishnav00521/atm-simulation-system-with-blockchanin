package app.cashflow.dashboard;

import app.cashflow.dashboard.Forecast.Open;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ForecastTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 15);

    private static Open open(String balance, int dueInDays, Integer delay) {
        return new Open(new BigDecimal(balance), TODAY.plusDays(dueInDays), delay);
    }

    private static BigDecimal inWeek(Forecast.Result result, int week) {
        return result.weeks().get(week - 1).expected();
    }

    @Test
    void thereAreTwelveWeeksStartingTodayWithNothingInThemWhenNothingIsOwed() {
        var result = Forecast.of(TODAY, List.of());

        assertThat(result.weeks()).hasSize(12);
        assertThat(result.weeks().get(0).start()).isEqualTo(TODAY);
        assertThat(result.weeks().get(0).end()).isEqualTo(TODAY.plusDays(6));
        assertThat(result.weeks().get(11).start()).isEqualTo(TODAY.plusDays(77));
        assertThat(result.weeks().get(11).end()).isEqualTo(TODAY.plusDays(83));
        assertThat(result.total()).isEqualByComparingTo("0");
    }

    @Test
    void aWeekIsSevenDaysAndTheBoundariesFallWhereTheyShould() {
        var result = Forecast.of(TODAY, List.of(
                open("1.00", 0, null), open("2.00", 6, null),        // week 1: today and the sixth day
                open("4.00", 7, null), open("8.00", 13, null),       // week 2
                open("16.00", 83, null),                             // week 12: its last day
                open("32.00", 84, null)));                           // the first day after: later

        assertThat(inWeek(result, 1)).isEqualByComparingTo("3.00");
        assertThat(inWeek(result, 2)).isEqualByComparingTo("12.00");
        assertThat(inWeek(result, 12)).isEqualByComparingTo("16.00");
        assertThat(result.later()).isEqualByComparingTo("32.00");
        assertThat(result.laterInvoices()).isEqualTo(1);
    }

    @Test
    void whatIsAlreadyOverdueIsExpectedInTheCurrentWeek() {
        var result = Forecast.of(TODAY, List.of(open("500.00", -90, null), open("250.00", -1, 3)));

        assertThat(inWeek(result, 1)).isEqualByComparingTo("750.00");
        assertThat(result.weeks().get(0).invoices()).isEqualTo(2);
    }

    @Test
    void aBuyersUsualDelayMovesTheirMoneyLater() {
        var result = Forecast.of(TODAY, List.of(open("100.00", 3, 10), open("100.00", 3, 0)));

        assertThat(inWeek(result, 1)).isEqualByComparingTo("100.00");  // no delay: due in 3 days
        assertThat(inWeek(result, 2)).isEqualByComparingTo("100.00");  // 3 + 10 days: the 13th, still week 2
        var further = Forecast.of(TODAY, List.of(open("100.00", 3, 11)));
        assertThat(inWeek(further, 3)).isEqualByComparingTo("100.00"); // the 14th day starts week 3
    }

    @Test
    void moneyFromBuyersWithNoHistoryIsMarkedAsOnlyPlacedOnItsDueDate() {
        var result = Forecast.of(TODAY, List.of(open("300.00", 2, null), open("200.00", 2, 4)));

        var week = result.weeks().get(0);
        assertThat(week.expected()).isEqualByComparingTo("500.00");
        assertThat(week.withoutHistory()).isEqualByComparingTo("300.00");
    }

    @Test
    void anInvoiceWithNoDueDateCannotBePlacedButIsNotLost() {
        var result = Forecast.of(TODAY, List.of(new Open(new BigDecimal("700.00"), null, null), open("50.00", 1, null)));

        assertThat(result.notPlaced()).isEqualByComparingTo("700.00");
        assertThat(result.notPlacedInvoices()).isEqualTo(1);
        assertThat(inWeek(result, 1)).isEqualByComparingTo("50.00");
        assertThat(result.total()).isEqualByComparingTo("750.00");
    }

    @Test
    void thePaiseAddUpExactlyAndNothingIsInTwoPlaces() {
        // Amounts that a double would get wrong
        List<Open> many = new java.util.ArrayList<>();
        for (int i = 0; i < 300; i++) {
            many.add(open("0.10", (i * 7) % 120 - 10, i % 3 == 0 ? null : i % 11));
        }
        many.add(new Open(new BigDecimal("0.20"), null, null));
        var result = Forecast.of(TODAY, many);

        BigDecimal parts = result.weeks().stream().map(Forecast.Week::expected).reduce(BigDecimal.ZERO, BigDecimal::add)
                .add(result.later()).add(result.notPlaced());
        assertThat(parts).isEqualByComparingTo("30.20");
        assertThat(result.total()).isEqualByComparingTo("30.20");
        int invoices = result.weeks().stream().mapToInt(Forecast.Week::invoices).sum()
                + result.laterInvoices() + result.notPlacedInvoices();
        assertThat(invoices).isEqualTo(301);
    }

    @Test
    void nothingOwedIsLeftOut() {
        var result = Forecast.of(TODAY, List.of(open("0.00", 1, null), open("-5.00", 1, null)));
        assertThat(result.total()).isEqualByComparingTo("0");
        assertThat(result.weeks().stream().mapToInt(Forecast.Week::invoices).sum()).isZero();
    }
}
