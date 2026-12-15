package app.cashflow;

import app.cashflow.config.AppProperties.BankRate;
import app.cashflow.rules.Interest;
import app.cashflow.rules.PaymentRules;
import app.cashflow.rules.PaymentRules.Reason;
import app.cashflow.rules.PaymentRules.Supplier;
import app.cashflow.rules.PaymentRules.Terms;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The CA's worked examples belong here, one test each, once they exist. */
class RulesTest {

    private static final Supplier MICRO = new Supplier("MICRO", "MANUFACTURING", true);
    private static final LocalDate DELIVERED = LocalDate.of(2026, 1, 10);

    @Test
    void agreedTermsWithinTheLimitStand() {
        var a = PaymentRules.assess(MICRO, new Terms(true, 30), DELIVERED, null, null);
        assertThat(a.reason()).isEqualTo(Reason.LAW_AGREED);
        assertThat(a.dueDate()).isEqualTo(LocalDate.of(2026, 2, 9));
    }

    @Test
    void longerAgreedTermsAreCappedAt45Days() {
        var a = PaymentRules.assess(MICRO, new Terms(true, 90), DELIVERED, null, null);
        assertThat(a.reason()).isEqualTo(Reason.LAW_CAPPED);
        assertThat(a.dueDate()).isEqualTo(DELIVERED.plusDays(45));
    }

    @Test
    void withoutAWrittenAgreementItIs15Days() {
        var a = PaymentRules.assess(MICRO, new Terms(false, 60), DELIVERED, null, null);
        assertThat(a.reason()).isEqualTo(Reason.LAW_NO_AGREEMENT);
        assertThat(a.dueDate()).isEqualTo(DELIVERED.plusDays(15));
    }

    @Test
    void tradersMediumAndUnregisteredSuppliersKeepTheirOwnTerms() {
        for (var supplier : List.of(new Supplier("MICRO", "TRADING", true),
                new Supplier("MEDIUM", "SERVICES", true), new Supplier("SMALL", "SERVICES", false))) {
            var a = PaymentRules.assess(supplier, new Terms(true, 90), DELIVERED, null, null);
            assertThat(a.lawApplies()).isFalse();
            assertThat(a.dueDate()).isEqualTo(DELIVERED.plusDays(90));
        }
    }

    @Test
    void anObjectionInTimeMovesAcceptanceAndALateOneDoesNot() {
        Terms terms = new Terms(false, null);
        var open = PaymentRules.assess(MICRO, terms, DELIVERED, DELIVERED.plusDays(5), null);
        assertThat(open.reason()).isEqualTo(Reason.OBJECTION_OPEN);
        assertThat(open.dueDate()).isNull();

        var removed = PaymentRules.assess(MICRO, terms, DELIVERED, DELIVERED.plusDays(5), DELIVERED.plusDays(20));
        assertThat(removed.dueDate()).isEqualTo(DELIVERED.plusDays(35));

        var late = PaymentRules.assess(MICRO, terms, DELIVERED, DELIVERED.plusDays(16), null);
        assertThat(late.dueDate()).isEqualTo(DELIVERED.plusDays(15));
    }

    private static final List<BankRate> RATES = List.of(new BankRate(LocalDate.of(2025, 1, 1), new BigDecimal("6.00")));

    @Test
    void interestIsThreeTimesTheBankRateCompoundedEachMonth() {
        LocalDate due = LocalDate.of(2026, 1, 1);
        // 31 days of simple interest: 100000 x 18% x 31/365
        assertThat(Interest.calculate(new BigDecimal("100000"), due, due.plusDays(31), List.of(), RATES))
                .contains(new BigDecimal("1528.77"));
        // The next 28 days earn interest on 101528.77
        assertThat(Interest.calculate(new BigDecimal("100000"), due, LocalDate.of(2026, 3, 1), List.of(), RATES))
                .contains(new BigDecimal("2930.70"));
    }

    @Test
    void partPaymentsReduceWhatEarnsInterestAndItStopsWhenThePrincipalIsPaid() {
        LocalDate due = LocalDate.of(2026, 1, 1);
        var payments = List.of(new Interest.Payment(due.plusDays(10), new BigDecimal("100000")));
        var tenDays = new BigDecimal("493.15");
        assertThat(Interest.calculate(new BigDecimal("100000"), due, due.plusDays(10), payments, RATES))
                .contains(tenDays);
        assertThat(Interest.calculate(new BigDecimal("100000"), due, due.plusDays(300), payments, RATES))
                .contains(tenDays);
    }

    @Test
    void anUnknownRateGivesNoFigureRatherThanAGuess() {
        LocalDate due = LocalDate.of(2024, 1, 1);
        assertThat(Interest.calculate(BigDecimal.TEN, due, due.plusDays(5), List.of(), RATES)).isEmpty();
    }
}
