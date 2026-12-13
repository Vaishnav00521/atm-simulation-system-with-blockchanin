package app.cashflow.rules;

import java.time.LocalDate;

/**
 * When an invoice falls due.
 *
 * DRAFT: a reading of sections 2(b) and 15 of the MSMED Act 2006, not yet checked by a CA.
 * - The law protects suppliers registered on Udyam as micro or small that make goods or
 *   provide services; not traders and not medium enterprises.
 * - With a written agreement payment is due on the agreed day, at most 45 days after
 *   acceptance; without one, within 15 days of acceptance.
 * - Goods are accepted on delivery unless the buyer objects in writing within 15 days;
 *   then on the day the supplier removes the objection.
 */
public final class PaymentRules {

    public static final int MAX_DAYS = 45;
    public static final int NO_AGREEMENT_DAYS = 15;
    public static final int DEFAULT_TERMS_DAYS = 30;
    private static final int OBJECTION_WINDOW_DAYS = 15;

    public record Supplier(String category, String activity, boolean udyamRegistered) {}

    public record Terms(boolean written, Integer days) {}

    public enum Reason {
        LAW_AGREED, LAW_CAPPED, LAW_NO_AGREEMENT,
        TERMS_TRADER, TERMS_MEDIUM, TERMS_UNREGISTERED,
        OBJECTION_OPEN
    }

    /** dueDate is null while an objection is unresolved. */
    public record Assessment(Reason reason, LocalDate dueDate) {
        public boolean lawApplies() {
            return switch (reason) {
                case LAW_AGREED, LAW_CAPPED, LAW_NO_AGREEMENT, OBJECTION_OPEN -> true;
                default -> false;
            };
        }
    }

    private PaymentRules() {}

    public static Assessment assess(Supplier supplier, Terms terms, LocalDate deliveredOn,
                                    LocalDate objectedOn, LocalDate objectionRemovedOn) {
        int agreed = terms.days() == null ? DEFAULT_TERMS_DAYS : terms.days();
        Reason outside = !supplier.udyamRegistered() ? Reason.TERMS_UNREGISTERED
                : "TRADING".equals(supplier.activity()) ? Reason.TERMS_TRADER
                : "MEDIUM".equals(supplier.category()) ? Reason.TERMS_MEDIUM
                : null;
        if (outside != null) {
            return new Assessment(outside, deliveredOn.plusDays(agreed));
        }

        LocalDate accepted = deliveredOn;
        if (objectedOn != null && !objectedOn.isAfter(deliveredOn.plusDays(OBJECTION_WINDOW_DAYS))) {
            if (objectionRemovedOn == null) {
                return new Assessment(Reason.OBJECTION_OPEN, null);
            }
            accepted = objectionRemovedOn;
        }
        if (!terms.written() || terms.days() == null) {
            return new Assessment(Reason.LAW_NO_AGREEMENT, accepted.plusDays(NO_AGREEMENT_DAYS));
        }
        return terms.days() > MAX_DAYS
                ? new Assessment(Reason.LAW_CAPPED, accepted.plusDays(MAX_DAYS))
                : new Assessment(Reason.LAW_AGREED, accepted.plusDays(terms.days()));
    }
}
