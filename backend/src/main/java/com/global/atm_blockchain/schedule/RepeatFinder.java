package com.global.atm_blockchain.schedule;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Spots a transfer that has been made, to the same person, for a similar amount, on a similar day,
 * in three months running, so that the person can be offered a schedule. Pure: it reads a list and
 * answers a list. It is conservative on purpose: two payments in a month, a missing month, an
 * amount that moved by more than a tenth or a day that moved by more than three all mean "no".
 */
public final class RepeatFinder {

    /** A successful outgoing transfer. */
    public record Payment(String recipient, BigDecimal amount, LocalDate date) {}

    /** What to offer: the amount last paid and a day of the month that fits. */
    public record Suggestion(String recipient, BigDecimal amount, int dayOfMonth, int months, String cronExpression) {}

    static final BigDecimal AMOUNT_SPREAD = new BigDecimal("0.10");
    static final int DAY_SPREAD = 3;
    static final int MONTHS = 3;
    /** A day every month has, so that a run never falls on a missing 31st. */
    static final int LAST_SAFE_DAY = 28;

    private RepeatFinder() {}

    public static List<Suggestion> find(List<Payment> payments, YearMonth now) {
        Map<String, Map<YearMonth, List<Payment>>> byRecipient = new TreeMap<>();
        for (Payment payment : payments) {
            byRecipient.computeIfAbsent(payment.recipient().toLowerCase(Locale.ROOT), k -> new TreeMap<>())
                    .computeIfAbsent(YearMonth.from(payment.date()), k -> new ArrayList<>()).add(payment);
        }
        List<Suggestion> found = new ArrayList<>();
        for (Map<YearMonth, List<Payment>> months : byRecipient.values()) {
            // This month's payment counts if it is already made; otherwise the last three full months
            for (YearMonth last : List.of(now, now.minusMonths(1))) {
                Suggestion suggestion = pattern(months, last);
                if (suggestion != null) {
                    found.add(suggestion);
                    break;
                }
            }
        }
        found.sort(Comparator.comparing(Suggestion::recipient, String.CASE_INSENSITIVE_ORDER));
        return found;
    }

    private static Suggestion pattern(Map<YearMonth, List<Payment>> months, YearMonth last) {
        List<Payment> chosen = new ArrayList<>(MONTHS);
        for (int back = MONTHS - 1; back >= 0; back--) {
            List<Payment> inMonth = months.get(last.minusMonths(back));
            // One payment a month, or it is not a monthly habit
            if (inMonth == null || inMonth.size() != 1) {
                return null;
            }
            chosen.add(inMonth.get(0));
        }
        BigDecimal smallest = chosen.stream().map(Payment::amount).min(Comparator.naturalOrder()).orElseThrow();
        BigDecimal largest = chosen.stream().map(Payment::amount).max(Comparator.naturalOrder()).orElseThrow();
        if (smallest.signum() <= 0
                || largest.subtract(smallest).divide(smallest, 4, RoundingMode.HALF_UP).compareTo(AMOUNT_SPREAD) > 0) {
            return null;
        }
        List<Integer> days = chosen.stream().map(p -> p.date().getDayOfMonth()).sorted().toList();
        if (days.get(days.size() - 1) - days.get(0) > DAY_SPREAD) {
            return null;
        }
        Payment latest = chosen.get(chosen.size() - 1);
        int day = Math.min(days.get(days.size() / 2), LAST_SAFE_DAY);
        return new Suggestion(latest.recipient(), latest.amount(), day, MONTHS, "0 0 9 " + day + " * *");
    }
}
