package app.cashflow.invoice;

import app.cashflow.common.ApiException;
import app.cashflow.common.Db;
import app.cashflow.config.AppProperties;
import app.cashflow.rules.Interest;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Reading invoices, always within one business, and describing them to the web app. */
@Component
public class Invoices {

    private final Db db;
    private final AppProperties properties;

    public Invoices(Db db, AppProperties properties) {
        this.db = db;
        this.properties = properties;
    }

    public List<Invoice> all(long business) {
        return db.sql(Invoice.SELECT + "where i.business_id = ? order by i.invoice_date desc, i.id desc")
                .params(business).query(Invoice::map).list();
    }

    public Invoice require(long business, long id) {
        return db.sql(Invoice.SELECT + "where i.business_id = ? and i.id = ?")
                .params(business, id).query(Invoice::map).optional()
                .orElseThrow(() -> ApiException.notFound("Invoice"));
    }

    /** Holds the invoice until the transaction ends, so two payments cannot both fit into one balance. */
    public Invoice lock(long business, long id) {
        db.sql("select id from invoices where business_id = ? and id = ? for update")
                .params(business, id).query(Long.class).optional()
                .orElseThrow(() -> ApiException.notFound("Invoice"));
        return require(business, id);
    }

    /** Null when the law does not apply, nothing is late, or the Bank Rate is not known. */
    public BigDecimal interest(Invoice invoice) {
        if (!invoice.lawApplies() || invoice.dueDate() == null || invoice.cancelled()) {
            return null;
        }
        LocalDate today = db.today();
        if (!today.isAfter(invoice.dueDate())) {
            return null;
        }
        List<Interest.Payment> payments = db.sql("select received_on, amount from payments "
                        + "where invoice_id = ? and reversed = false order by received_on, id")
                .params(invoice.id())
                .query((rs, i) -> new Interest.Payment(rs.getObject(1, LocalDate.class), rs.getBigDecimal(2)))
                .list();
        return Interest.calculate(invoice.total(), invoice.dueDate(), today, payments,
                        properties.rules().bankRates())
                .filter(amount -> amount.signum() > 0).orElse(null);
    }

    public Map<String, Object> summary(Invoice i) {
        LocalDate today = db.today();
        var map = new java.util.LinkedHashMap<String, Object>();
        map.put("id", i.id());
        map.put("number", i.number());
        map.put("buyerId", i.buyerId());
        map.put("buyerName", i.buyerName());
        map.put("invoiceDate", i.invoiceDate());
        map.put("dueDate", i.dueDate());
        map.put("total", i.total());
        map.put("paid", i.paid());
        map.put("balance", i.balance());
        map.put("status", i.status(today));
        map.put("daysOverdue", i.daysOverdue(today));
        return map;
    }

    public Map<String, Object> detail(Invoice i) {
        Map<String, Object> map = summary(i);
        map.put("deliveryDate", i.deliveryDate());
        map.put("description", i.description());
        map.put("subtotal", i.subtotal());
        map.put("tax", i.tax());
        map.put("writtenAgreement", i.writtenAgreement());
        map.put("paymentDays", i.paymentDays());
        map.put("objectedOn", i.objectedOn());
        map.put("objectionRemovedOn", i.objectionRemovedOn());
        map.put("reason", i.reason().name());
        map.put("lawApplies", i.lawApplies());
        map.put("interest", interest(i));
        map.put("rulesConfirmed", properties.rules().confirmed());
        map.put("payLink", properties.publicUrl() + "/pay/" + i.payToken());
        map.put("payments", db.sql("select id as \"id\", amount as \"amount\", received_on as \"receivedOn\", "
                        + "method as \"method\", reference as \"reference\", reversed as \"reversed\" "
                        + "from payments where invoice_id = ? order by received_on, id")
                .params(i.id()).query().listOfRows());
        map.put("reminders", db.sql("select id as \"id\", step as \"step\", channel as \"channel\", "
                        + "body as \"body\", prepared_at as \"preparedAt\", sent_at as \"sentAt\" "
                        + "from reminders where invoice_id = ? order by id")
                .params(i.id()).query().listOfRows());
        return map;
    }
}
