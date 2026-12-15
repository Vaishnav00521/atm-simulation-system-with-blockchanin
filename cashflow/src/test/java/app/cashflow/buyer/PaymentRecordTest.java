package app.cashflow.buyer;

import app.cashflow.buyer.PaymentRecord.Bill;
import app.cashflow.buyer.PaymentRecord.Payment;
import app.cashflow.buyer.PaymentRecord.Settled;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentRecordTest {

    private static final LocalDate DUE = LocalDate.of(2026, 6, 30);

    private static Bill bill(long id, String total, LocalDate due) {
        return new Bill(id, "INV-" + id, new BigDecimal(total), due, false);
    }

    private static Payment pay(String amount, LocalDate on) {
        return new Payment(on, new BigDecimal(amount));
    }

    private static Settled settled(long id, LocalDate due, LocalDate paid) {
        return PaymentRecord.settle(bill(id, "100.00", due), List.of(pay("100.00", paid))).orElseThrow();
    }

    @Test
    void anInvoiceIsPaidOnTheDayThePaymentThatClearedItWasReceived() {
        var settled = PaymentRecord.settle(bill(1, "1000.00", DUE),
                List.of(pay("400.00", DUE.minusDays(5)), pay("600.00", DUE.plusDays(12)))).orElseThrow();
        assertThat(settled.paidOn()).isEqualTo(DUE.plusDays(12));
        assertThat(settled.daysLate()).isEqualTo(12);
    }

    @Test
    void aPartPaymentIsNotPaid() {
        assertThat(PaymentRecord.settle(bill(1, "1000.00", DUE), List.of(pay("999.99", DUE)))).isEmpty();
        assertThat(PaymentRecord.settle(bill(1, "1000.00", DUE), List.of())).isEmpty();
    }

    @Test
    void aCancelledInvoiceIsLeftOutHoweverMuchWasReceived() {
        var cancelled = new Bill(1, "INV-1", new BigDecimal("100.00"), DUE, true);
        assertThat(PaymentRecord.settle(cancelled, List.of(pay("100.00", DUE)))).isEmpty();
    }

    @Test
    void paidEarlyIsNotLateAndPaidOnTheDueDayIsNotLate() {
        assertThat(settled(1, DUE, DUE.minusDays(9)).daysLate()).isZero();
        assertThat(settled(2, DUE, DUE).daysLate()).isZero();
        assertThat(settled(3, DUE, DUE.plusDays(1)).daysLate()).isEqualTo(1);
    }

    @Test
    void theShareLateAndTheAverageDaysLateComeFromTheInvoicesThatWerePaid() {
        var record = PaymentRecord.of(List.of(
                settled(1, DUE, DUE.plusDays(10)), settled(2, DUE, DUE.plusDays(20)),
                settled(3, DUE, DUE.minusDays(4)), settled(4, DUE, DUE.plusDays(30))));

        assertThat(record.paid()).isEqualTo(4);
        assertThat(record.rated()).isEqualTo(4);
        assertThat(record.late()).isEqualTo(3);
        assertThat(record.averageDaysLate()).isEqualTo(20);       // 60 days over the 3 late ones
        assertThat(record.typicalDelayDays()).isEqualTo(15);      // 60 days over all 4: early counts as none
        assertThat(record.lateShare()).isEqualTo(0.75);
    }

    @Test
    void anInvoiceOnHoldIsPaidButCannotBeLate() {
        var record = PaymentRecord.of(List.of(settled(1, null, DUE), settled(2, DUE, DUE.plusDays(8))));

        assertThat(record.paid()).isEqualTo(2);
        assertThat(record.rated()).isEqualTo(1);
        assertThat(record.late()).isEqualTo(1);
        assertThat(record.averageDaysLate()).isEqualTo(8);
    }

    @Test
    void nobodyLateHasNoAverageAndNoHistoryIsSaidNotShownAsZero() {
        var onTime = PaymentRecord.of(List.of(settled(1, DUE, DUE)));
        assertThat(onTime.late()).isZero();
        assertThat(onTime.averageDaysLate()).isNull();
        assertThat(onTime.typicalDelayDays()).isZero();

        var none = PaymentRecord.of(List.of());
        assertThat(none).isSameAs(PaymentRecord.NONE);
        assertThat(none.paid()).isZero();
        assertThat(none.averageDaysLate()).isNull();
        assertThat(none.typicalDelayDays()).isNull();
        assertThat(none.lateShare()).isZero();
    }

    @Test
    void averagesRoundHalfUp() {
        // 1 and 4 days late: 2.5 rounds to 3
        var record = PaymentRecord.of(List.of(settled(1, DUE, DUE.plusDays(1)), settled(2, DUE, DUE.plusDays(4))));
        assertThat(record.averageDaysLate()).isEqualTo(3);
    }

    @Test
    void theSixMostRecentCome_newestFirst() {
        List<Settled> all = new ArrayList<>();
        for (int i = 1; i <= 9; i++) {
            all.add(settled(i, DUE, DUE.plusDays(i)));
        }
        var record = PaymentRecord.of(all);

        assertThat(record.paid()).isEqualTo(9);
        assertThat(record.recent()).extracting(Settled::invoiceId).containsExactly(9L, 8L, 7L, 6L, 5L, 4L);
    }
}
