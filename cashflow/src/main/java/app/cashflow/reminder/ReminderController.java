package app.cashflow.reminder;

import app.cashflow.business.Access;
import app.cashflow.buyer.PaymentRecord;
import app.cashflow.buyer.PaymentRecords;
import app.cashflow.common.ApiException;
import app.cashflow.common.Db;
import app.cashflow.config.AppProperties;
import app.cashflow.invoice.Invoice;
import app.cashflow.invoice.Invoices;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reminders are written here and sent by the owner from their own phone: the app opens
 * WhatsApp or the SMS app with the message filled in. That needs no provider, costs
 * nothing, and comes from a number the buyer knows.
 */
@RestController
@RequestMapping("/api/businesses/{business}")
public class ReminderController {

    record Request(@NotNull @Pattern(regexp = "WHATSAPP|SMS") String channel) {}

    private final Db db;
    private final Access access;
    private final Invoices invoices;
    private final AppProperties properties;
    private final PaymentRecords records;

    public ReminderController(Db db, Access access, Invoices invoices, AppProperties properties,
                              PaymentRecords records) {
        this.db = db;
        this.access = access;
        this.invoices = invoices;
        this.properties = properties;
        this.records = records;
    }

    /** Invoices whose next reminder has come due and has not been sent. */
    @GetMapping("/reminders/due")
    List<Map<String, Object>> due(@AuthenticationPrincipal Long userId, @PathVariable long business) {
        access.require(business, userId, Access.Role.VIEWER);
        return dueReminders(business);
    }

    public List<Map<String, Object>> dueReminders(long business) {
        return dueReminders(business, invoices.all(business));
    }

    /** As above, for a caller that has already read this business's invoices. */
    public List<Map<String, Object>> dueReminders(long business, List<Invoice> all) {
        LocalDate today = db.today();
        // Read once for the whole business, not once for every invoice
        Set<String> sent = new HashSet<>(db.sql("select invoice_id, step from reminders "
                        + "where business_id = ? and sent_at is not null")
                .params(business).query((rs, n) -> rs.getLong(1) + " " + rs.getString(2)).list());
        Set<Long> muted = new HashSet<>(db.sql("select id from buyers where business_id = ? and no_reminders")
                .params(business).query(Long.class).list());
        List<Map<String, Object>> result = new ArrayList<>();
        for (Invoice i : all) {
            step(i, today).ifPresent(step -> {
                if (!sent.contains(i.id() + " " + step.name()) && !muted.contains(i.buyerId())) {
                    var row = invoices.summary(i);
                    row.put("step", step.name());
                    result.add(row);
                }
            });
        }
        if (properties.features().paymentRecord()) {
            order(result, records.byBuyer(business, all));
        }
        return result;
    }

    /**
     * Those who most often pay late first, then the most overdue, then the largest. A buyer with no
     * history is neither favoured nor held back. The order only decides who is asked first.
     */
    private static void order(List<Map<String, Object>> rows, Map<Long, PaymentRecord> records) {
        Comparator<Map<String, Object>> byLateShare = Comparator.comparingDouble(row ->
                -records.getOrDefault(((Number) row.get("buyerId")).longValue(), PaymentRecord.NONE).lateShare());
        rows.sort(byLateShare
                .thenComparing(row -> -((Number) row.get("daysOverdue")).longValue())
                .thenComparing(row -> ((java.math.BigDecimal) row.get("balance")).negate())
                .thenComparing(row -> ((Number) row.get("id")).longValue()));
    }

    private static Optional<Step> step(Invoice i, LocalDate today) {
        String status = i.status(today);
        if (!"OPEN".equals(status) && !"OVERDUE".equals(status)) {
            return Optional.empty();
        }
        return Step.at(i.dueDate(), today);
    }

    @PostMapping("/invoices/{id}/reminders")
    @Transactional
    Map<String, Object> prepare(@AuthenticationPrincipal Long userId, @PathVariable long business,
                                @PathVariable long id, @Valid @RequestBody Request request) {
        access.require(business, userId, Access.Role.STAFF);
        Invoice invoice = invoices.require(business, id);
        LocalDate today = db.today();
        String status = invoice.status(today);
        if (!"OPEN".equals(status) && !"OVERDUE".equals(status)) {
            throw ApiException.badRequest("There is nothing to remind about on this invoice");
        }
        record Buyer(String name, String phone, String language, boolean muted) {}
        Buyer buyer = db.sql("select name, phone, language, no_reminders from buyers where id = ?")
                .params(invoice.buyerId())
                .query((rs, n) -> new Buyer(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBoolean(4)))
                .single();
        if (buyer.muted()) {
            throw ApiException.badRequest("Reminders are switched off for this buyer");
        }
        if (buyer.phone() == null) {
            throw ApiException.badRequest("Add the buyer's mobile number first");
        }
        String seller = db.sql("select legal_name from businesses where id = ?").params(business)
                .query(String.class).single();

        String step = Step.at(invoice.dueDate(), today).orElse(Step.EARLY).name();
        // The same reminder asked for again the same day is the one already prepared, not a copy:
        // that is what lets someone leave "send today's reminders" halfway and come back to it
        var earlier = db.sql("select id, body from reminders where business_id = ? and invoice_id = ? and step = ? "
                        + "and channel = ? and sent_at is null and prepared_at >= ? order by id desc")
                .params(business, id, step, request.channel(), today.atStartOfDay(Db.INDIA).toOffsetDateTime())
                .query((rs, n) -> Map.entry(rs.getLong(1), rs.getString(2))).list();
        long reminderId;
        String body;
        if (!earlier.isEmpty()) {
            reminderId = earlier.get(0).getKey();
            body = earlier.get(0).getValue();
        } else {
            body = ReminderTexts.write(new ReminderTexts.Facts(buyer.name(), seller, invoice.number(),
                            invoice.balance(), invoice.dueDate(), "OVERDUE".equals(status), invoice.daysOverdue(today),
                            invoice.reason(), invoice.lawApplies(), properties.publicUrl() + "/pay/" + invoice.payToken()),
                    buyer.language(), properties.rules().confirmed());
            reminderId = db.insert("insert into reminders (business_id, invoice_id, step, channel, language, body, "
                            + "prepared_by, prepared_at) values (?, ?, ?, ?, ?, ?, ?, ?)",
                    business, id, step, request.channel(), buyer.language(), body, userId, db.now());
        }

        String encoded = URLEncoder.encode(body, StandardCharsets.UTF_8).replace("+", "%20");
        String link = "WHATSAPP".equals(request.channel())
                ? "https://wa.me/" + buyer.phone().substring(1) + "?text=" + encoded
                : "sms:" + buyer.phone() + "?body=" + encoded;
        return Map.of("id", reminderId, "body", body, "link", link);
    }

    /** The app cannot see whether the message left the phone, so the person says so. */
    @PostMapping("/reminders/{reminderId}/sent")
    @Transactional
    void sent(@AuthenticationPrincipal Long userId, @PathVariable long business, @PathVariable long reminderId) {
        access.require(business, userId, Access.Role.STAFF);
        if (db.sql("update reminders set sent_at = ? where business_id = ? and id = ? and sent_at is null")
                .params(db.now(), business, reminderId).update() == 0) {
            throw ApiException.notFound("Unsent reminder");
        }
        access.audit(business, userId, "REMINDER_SENT", "reminder " + reminderId);
    }
}
