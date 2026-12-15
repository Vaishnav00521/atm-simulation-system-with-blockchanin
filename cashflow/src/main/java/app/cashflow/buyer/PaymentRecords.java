package app.cashflow.buyer;

import app.cashflow.common.Db;
import app.cashflow.invoice.Invoice;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Reads what {@link PaymentRecord} needs, always within one business. */
@Component
public class PaymentRecords {

    private final Db db;

    public PaymentRecords(Db db) {
        this.db = db;
    }

    /**
     * The record of every buyer of this business that has one, by buyer id. The caller passes the
     * business's invoices when it has already read them. A buyer with no paid invoice is absent.
     */
    public Map<Long, PaymentRecord> byBuyer(long business, List<Invoice> invoices) {
        Map<Long, List<PaymentRecord.Payment>> paymentsOf = new HashMap<>();
        db.sql("select invoice_id, received_on, amount from payments "
                        + "where business_id = ? and reversed = false order by received_on, id")
                .params(business)
                .query((rs, n) -> Map.entry(rs.getLong(1),
                        new PaymentRecord.Payment(rs.getObject(2, java.time.LocalDate.class), rs.getBigDecimal(3))))
                .list()
                .forEach(e -> paymentsOf.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue()));

        Map<Long, List<PaymentRecord.Settled>> settledOf = new HashMap<>();
        for (Invoice invoice : invoices) {
            var bill = new PaymentRecord.Bill(invoice.id(), invoice.number(), invoice.total(), invoice.dueDate(),
                    invoice.cancelled());
            PaymentRecord.settle(bill, paymentsOf.getOrDefault(invoice.id(), List.of()))
                    .ifPresent(s -> settledOf.computeIfAbsent(invoice.buyerId(), k -> new ArrayList<>()).add(s));
        }
        Map<Long, PaymentRecord> records = new HashMap<>();
        settledOf.forEach((buyer, settled) -> records.put(buyer, PaymentRecord.of(settled)));
        return records;
    }
}
