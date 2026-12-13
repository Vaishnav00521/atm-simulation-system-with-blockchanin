package app.cashflow.invoice;

import app.cashflow.auth.Secrets;
import app.cashflow.business.Access;
import app.cashflow.common.ApiException;
import app.cashflow.common.Db;
import app.cashflow.config.AppProperties;
import app.cashflow.rules.PaymentRules;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Saving invoices and payments. Callers check access and hold the transaction. */
@Component
public class Ledger {

    private final Db db;
    private final Access access;
    private final AppProperties properties;

    public Ledger(Db db, Access access, AppProperties properties) {
        this.db = db;
        this.access = access;
        this.properties = properties;
    }

    /** Works out the due date and keeps a copy of the terms it was worked out from. */
    public long create(long business, long userId, NewInvoice n) {
        LocalDate delivered = n.deliveryDate() == null ? n.invoiceDate() : n.deliveryDate();
        requirePlausible(n.invoiceDate(), "invoiceDate");
        requirePlausible(delivered, "deliveryDate");

        record Seller(String category, String activity, boolean registered) {}
        Seller seller = db.sql("select udyam_category, activity, udyam_number from businesses where id = ?")
                .params(business)
                .query((rs, i) -> new Seller(rs.getString(1), rs.getString(2), rs.getString(3) != null))
                .single();
        record Terms(boolean written, Integer days) {}
        Terms terms = db.sql("select written_agreement, payment_days from buyers where business_id = ? and id = ?")
                .params(business, n.buyerId())
                .query((rs, i) -> new Terms(rs.getBoolean(1), rs.getObject(2, Integer.class)))
                .optional().orElseThrow(() -> ApiException.notFound("Buyer"));

        var assessment = PaymentRules.assess(
                new PaymentRules.Supplier(seller.category(), seller.activity(), seller.registered()),
                new PaymentRules.Terms(terms.written(), terms.days()), delivered, null, null);

        long id = db.insert("insert into invoices (business_id, buyer_id, number, invoice_date, delivery_date, "
                        + "description, subtotal, tax, total, udyam_category, activity, udyam_registered, "
                        + "written_agreement, payment_days, due_date, reason, rule_version, pay_token, created_at) "
                        + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                business, n.buyerId(), n.number().trim(), n.invoiceDate(), delivered, n.description(),
                n.subtotal(), n.tax(), n.subtotal().add(n.tax()), seller.category(), seller.activity(),
                seller.registered(), terms.written(), terms.days(), assessment.dueDate(),
                assessment.reason().name(), properties.rules().version(), Secrets.token(), db.now());
        access.audit(business, userId, "INVOICE_CREATED", n.number() + " for " + n.subtotal().add(n.tax()));
        return id;
    }

    public long addPayment(long business, long userId, Invoice invoice, BigDecimal amount, LocalDate receivedOn,
                           String method, String reference, String key) {
        if (receivedOn.isAfter(db.today())) {
            throw ApiException.badRequest("receivedOn cannot be in the future");
        }
        if (amount.compareTo(invoice.balance()) > 0) {
            throw ApiException.badRequest("Only " + invoice.balance().toPlainString() + " is outstanding");
        }
        long id = db.insert("insert into payments (business_id, invoice_id, amount, received_on, method, "
                        + "reference, idempotency_key, created_by, created_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                business, invoice.id(), amount, receivedOn, method, reference, key, userId, db.now());
        access.audit(business, userId, "PAYMENT_RECORDED", amount + " on " + invoice.number());
        return id;
    }

    public void requirePlausible(LocalDate date, String field) {
        LocalDate today = db.today();
        if (date.isAfter(today) || date.isBefore(today.minusYears(10))) {
            throw ApiException.badRequest(field + " must be within the last ten years and not in the future");
        }
    }
}
