package app.cashflow.rules;

import app.cashflow.config.AppProperties.BankRate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Interest on a late payment under section 16 of the MSMED Act: compound, with monthly
 * rests, at three times the RBI Bank Rate.
 *
 * DRAFT, to be confirmed by a CA: a day is 1/365 of a year; a part payment reduces the
 * principal first; interest stops growing once the principal is paid.
 */
public final class Interest {

    public record Payment(LocalDate on, BigDecimal amount) {}

    private Interest() {}

    /**
     * Interest from the day after dueDate up to and including asOf.
     * Empty when the rate for part of that period is not known.
     */
    public static Optional<BigDecimal> calculate(BigDecimal amount, LocalDate dueDate, LocalDate asOf,
                                                 List<Payment> payments, List<BankRate> rates) {
        BigDecimal principal = amount;
        BigDecimal compounded = BigDecimal.ZERO;   // interest added to the balance at monthly rests
        BigDecimal accrued = BigDecimal.ZERO;      // interest since the last rest
        for (Payment p : payments) {
            if (!p.on().isAfter(dueDate)) {
                principal = principal.subtract(p.amount());
            }
        }
        List<BankRate> sorted = rates.stream().sorted(Comparator.comparing(BankRate::from)).toList();

        int month = 1;
        LocalDate nextRest = dueDate.plusMonths(month);
        for (LocalDate day = dueDate.plusDays(1); !day.isAfter(asOf); day = day.plusDays(1)) {
            if (principal.signum() <= 0) {
                break;
            }
            BankRate rate = null;
            for (BankRate r : sorted) {
                if (!r.from().isAfter(day)) {
                    rate = r;
                }
            }
            if (rate == null) {
                return Optional.empty();
            }
            BigDecimal daily = principal.add(compounded)
                    .multiply(rate.rate().multiply(BigDecimal.valueOf(3)))
                    .divide(BigDecimal.valueOf(36_500), 10, RoundingMode.HALF_UP);
            accrued = accrued.add(daily);
            for (Payment p : payments) {
                if (p.on().equals(day)) {
                    principal = principal.subtract(p.amount());
                }
            }
            if (day.equals(nextRest)) {
                compounded = compounded.add(accrued);
                accrued = BigDecimal.ZERO;
                nextRest = dueDate.plusMonths(++month);
            }
        }
        return Optional.of(compounded.add(accrued).setScale(2, RoundingMode.HALF_UP));
    }
}
