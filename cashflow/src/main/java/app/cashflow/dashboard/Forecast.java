package app.cashflow.dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Expected money in for each of the next 12 weeks. An estimate from the owner's own records, not a
 * promise: each open balance is placed on its due date plus how late that buyer usually pays, or on
 * its due date when there is no history. A pure function with the date passed in.
 *
 * <p>Week 1 is today and the six days after it, week 2 the seven after that, and so on. Anything
 * that should already have arrived is placed in week 1. Amounts are added as {@link BigDecimal}, so
 * the weeks, "later" and "not placed" always add up to exactly what is owed.
 */
public final class Forecast {

    public static final int WEEKS = 12;

    /** An open balance. {@code delayDays} is null when the buyer has no history. */
    public record Open(BigDecimal balance, LocalDate dueDate, Integer delayDays) {}

    /**
     * @param expected       money placed in this week
     * @param withoutHistory the part of it from buyers with no history, placed on the due date only
     */
    public record Week(LocalDate start, LocalDate end, BigDecimal expected, BigDecimal withoutHistory, int invoices) {}

    /**
     * @param later       money placed after the 12 weeks
     * @param notPlaced   money on invoices with no due date (on hold), which cannot be placed
     */
    public record Result(List<Week> weeks, BigDecimal later, int laterInvoices, BigDecimal notPlaced,
                         int notPlacedInvoices, BigDecimal total) {}

    private Forecast() {}

    public static Result of(LocalDate today, List<Open> open) {
        BigDecimal[] expected = new BigDecimal[WEEKS];
        BigDecimal[] without = new BigDecimal[WEEKS];
        int[] count = new int[WEEKS];
        for (int i = 0; i < WEEKS; i++) {
            expected[i] = BigDecimal.ZERO.setScale(2);
            without[i] = BigDecimal.ZERO.setScale(2);
        }
        BigDecimal later = BigDecimal.ZERO.setScale(2);
        BigDecimal notPlaced = BigDecimal.ZERO.setScale(2);
        BigDecimal total = BigDecimal.ZERO.setScale(2);
        int laterCount = 0, notPlacedCount = 0;

        for (Open item : open) {
            if (item.balance().signum() <= 0) {
                continue;
            }
            total = total.add(item.balance());
            if (item.dueDate() == null) {
                notPlaced = notPlaced.add(item.balance());
                notPlacedCount++;
                continue;
            }
            LocalDate on = item.dueDate().plusDays(item.delayDays() == null ? 0 : item.delayDays());
            long days = Math.max(0, ChronoUnit.DAYS.between(today, on));
            int week = (int) Math.min(days / 7, WEEKS);
            if (week >= WEEKS) {
                later = later.add(item.balance());
                laterCount++;
                continue;
            }
            expected[week] = expected[week].add(item.balance());
            if (item.delayDays() == null) {
                without[week] = without[week].add(item.balance());
            }
            count[week]++;
        }
        List<Week> weeks = new ArrayList<>();
        for (int i = 0; i < WEEKS; i++) {
            weeks.add(new Week(today.plusDays(7L * i), today.plusDays(7L * i + 6), expected[i], without[i], count[i]));
        }
        return new Result(weeks, later, laterCount, notPlaced, notPlacedCount, total);
    }
}
