package app.cashflow.buyer;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * How one buyer has paid this business, from this business's own invoices and nothing else.
 * A pure function: no clock, no database, so the same invoices always give the same record.
 *
 * <p>An invoice counts as paid on the day the payment that brought the balance to nothing was
 * received. Cancelled invoices, invoices still owing money, and payments that were reversed are
 * left out. An invoice with no due date (on hold) is paid, but cannot be late.
 *
 * @param paid             invoices paid in full
 * @param rated            of those, the ones that had a due date, so could be on time or late
 * @param late             of those, the ones paid after the due date
 * @param averageDaysLate  days late on average across the late ones, rounded; null when none was late
 * @param typicalDelayDays days late on average across all rated ones, early counting as none, rounded;
 *                         null with no rated invoice. This is what the cash forecast adds to a due date
 * @param recent           the six paid most recently, newest first
 */
public record PaymentRecord(int paid, int rated, int late, Integer averageDaysLate, Integer typicalDelayDays,
                            List<Settled> recent) {

    private static final int RECENT = 6;

    /** One invoice paid in full. {@code daysLate} is 0 when paid on time or early, or when there was no due date. */
    public record Settled(long invoiceId, String number, LocalDate dueDate, LocalDate paidOn, long daysLate,
                          BigDecimal total) {}

    /** What is needed of an invoice. */
    public record Bill(long id, String number, BigDecimal total, LocalDate dueDate, boolean cancelled) {}

    /** What is needed of a payment that stands (not reversed). */
    public record Payment(LocalDate receivedOn, BigDecimal amount) {}

    /** No history at all. */
    public static final PaymentRecord NONE = new PaymentRecord(0, 0, 0, null, null, List.of());

    /**
     * Whether and when the invoice was paid in full. {@code payments} are in the order they were
     * recorded, earliest first; that order decides which payment cleared the balance.
     */
    public static Optional<Settled> settle(Bill bill, List<Payment> payments) {
        if (bill.cancelled() || bill.total().signum() <= 0) {
            return Optional.empty();
        }
        BigDecimal received = BigDecimal.ZERO;
        for (Payment payment : payments) {
            received = received.add(payment.amount());
            if (received.compareTo(bill.total()) >= 0) {
                long late = bill.dueDate() == null ? 0
                        : Math.max(0, ChronoUnit.DAYS.between(bill.dueDate(), payment.receivedOn()));
                return Optional.of(new Settled(bill.id(), bill.number(), bill.dueDate(), payment.receivedOn(), late,
                        bill.total()));
            }
        }
        return Optional.empty();
    }

    public static PaymentRecord of(List<Settled> settled) {
        if (settled.isEmpty()) {
            return NONE;
        }
        List<Settled> rated = settled.stream().filter(s -> s.dueDate() != null).toList();
        List<Settled> late = rated.stream().filter(s -> s.daysLate() > 0).toList();
        long lateDays = late.stream().mapToLong(Settled::daysLate).sum();
        List<Settled> recent = settled.stream()
                .sorted(Comparator.comparing(Settled::paidOn).thenComparingLong(Settled::invoiceId).reversed())
                .limit(RECENT).toList();
        return new PaymentRecord(settled.size(), rated.size(), late.size(),
                late.isEmpty() ? null : average(lateDays, late.size()),
                rated.isEmpty() ? null : average(lateDays, rated.size()), recent);
    }

    /** The share paid late, 0 to 1, for ordering; a buyer with no rated invoice counts as 0. */
    public double lateShare() {
        return rated == 0 ? 0 : (double) late / rated;
    }

    private static int average(long days, int count) {
        return BigDecimal.valueOf(days).divide(BigDecimal.valueOf(count), 0, RoundingMode.HALF_UP).intValue();
    }
}
