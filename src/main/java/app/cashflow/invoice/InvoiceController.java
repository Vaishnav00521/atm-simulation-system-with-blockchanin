package app.cashflow.invoice;

import app.cashflow.auth.Secrets;
import app.cashflow.business.Access;
import app.cashflow.common.ApiException;
import app.cashflow.common.Db;
import app.cashflow.rules.PaymentRules;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/businesses/{business}/invoices")
public class InvoiceController {

    record Objection(@NotNull LocalDate objectedOn, LocalDate removedOn) {}

    record NewPayment(
            @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal amount,
            @NotNull LocalDate receivedOn,
            @NotNull @Pattern(regexp = "UPI|BANK|CHEQUE|CASH|OTHER") String method,
            @Size(max = 100) String reference) {}

    private final Db db;
    private final Access access;
    private final Invoices invoices;
    private final Ledger ledger;

    public InvoiceController(Db db, Access access, Invoices invoices, Ledger ledger) {
        this.db = db;
        this.access = access;
        this.invoices = invoices;
        this.ledger = ledger;
    }

    @GetMapping
    List<Map<String, Object>> list(@AuthenticationPrincipal Long userId, @PathVariable long business) {
        access.require(business, userId, Access.Role.VIEWER);
        return invoices.all(business).stream().map(invoices::summary).toList();
    }

    @GetMapping("/{id}")
    Map<String, Object> one(@AuthenticationPrincipal Long userId, @PathVariable long business,
                            @PathVariable long id) {
        access.require(business, userId, Access.Role.VIEWER);
        return invoices.detail(invoices.require(business, id));
    }

    @PostMapping
    @Transactional
    Map<String, Object> create(@AuthenticationPrincipal Long userId, @PathVariable long business,
                               @Valid @RequestBody NewInvoice n) {
        access.require(business, userId, Access.Role.STAFF);
        return Map.of("id", ledger.create(business, userId, n));
    }

    @PostMapping("/{id}/cancel")
    @Transactional
    void cancel(@AuthenticationPrincipal Long userId, @PathVariable long business, @PathVariable long id) {
        access.require(business, userId, Access.Role.STAFF);
        Invoice invoice = invoices.lock(business, id);
        if (invoice.paid().signum() > 0) {
            throw ApiException.badRequest("Money has been received on this invoice. Reverse the payments first.");
        }
        db.sql("update invoices set cancelled = true where business_id = ? and id = ?").params(business, id).update();
        access.audit(business, userId, "INVOICE_CANCELLED", invoice.number());
    }

    /** The old link stops working: for when it reached the wrong person. */
    @PostMapping("/{id}/pay-link")
    @Transactional
    void replacePayLink(@AuthenticationPrincipal Long userId, @PathVariable long business, @PathVariable long id) {
        access.require(business, userId, Access.Role.STAFF);
        Invoice invoice = invoices.lock(business, id);
        db.sql("update invoices set pay_token = ? where business_id = ? and id = ?")
                .params(Secrets.token(), business, id).update();
        access.audit(business, userId, "PAY_LINK_REPLACED", invoice.number());
    }

    /** A written objection from the buyer moves the day of acceptance, and so the due date. */
    @PutMapping("/{id}/objection")
    @Transactional
    void objection(@AuthenticationPrincipal Long userId, @PathVariable long business, @PathVariable long id,
                   @Valid @RequestBody Objection o) {
        access.require(business, userId, Access.Role.STAFF);
        Invoice invoice = invoices.lock(business, id);
        if (o.objectedOn().isBefore(invoice.deliveryDate()) || o.objectedOn().isAfter(db.today())) {
            throw ApiException.badRequest("The objection date must be between delivery and today");
        }
        if (o.removedOn() != null && (o.removedOn().isBefore(o.objectedOn()) || o.removedOn().isAfter(db.today()))) {
            throw ApiException.badRequest("The removal date must be between the objection and today");
        }
        record Seller(String category, String activity, boolean registered) {}
        Seller seller = db.sql("select udyam_category, activity, udyam_registered from invoices where id = ?")
                .params(id)
                .query((rs, i) -> new Seller(rs.getString(1), rs.getString(2), rs.getBoolean(3))).single();
        var assessment = PaymentRules.assess(
                new PaymentRules.Supplier(seller.category(), seller.activity(), seller.registered()),
                new PaymentRules.Terms(invoice.writtenAgreement(), invoice.paymentDays()),
                invoice.deliveryDate(), o.objectedOn(), o.removedOn());
        db.sql("update invoices set objected_on = ?, objection_removed_on = ?, due_date = ?, reason = ? where id = ?")
                .params(o.objectedOn(), o.removedOn(), assessment.dueDate(), assessment.reason().name(), id)
                .update();
        access.audit(business, userId, "OBJECTION_RECORDED", invoice.number());
    }

    /** The Idempotency-Key makes a repeated request (a double tap, a retry) record one payment. */
    @PostMapping("/{id}/payments")
    @Transactional
    Map<String, Object> pay(@AuthenticationPrincipal Long userId, @PathVariable long business, @PathVariable long id,
                            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody NewPayment p) {
        access.require(business, userId, Access.Role.STAFF);
        if (key.isBlank() || key.length() > 80) {
            throw ApiException.badRequest("Idempotency-Key must be 1 to 80 characters");
        }
        Invoice invoice = invoices.lock(business, id);
        var earlier = db.sql("select id, invoice_id, amount from payments where business_id = ? and idempotency_key = ?")
                .params(business, key).query().listOfRows();
        if (!earlier.isEmpty()) {
            var row = earlier.get(0);
            if (((Number) row.get("invoice_id")).longValue() != id
                    || ((BigDecimal) row.get("amount")).compareTo(p.amount()) != 0) {
                throw new ApiException(HttpStatus.CONFLICT, "This request key was used for a different payment");
            }
            return Map.of("id", row.get("id"));
        }
        return Map.of("id", ledger.addPayment(business, userId, invoice, p.amount(), p.receivedOn(), p.method(),
                p.reference(), key));
    }

    /** A wrong entry is reversed, never deleted, so the history stays complete. */
    @PostMapping("/{id}/payments/{paymentId}/reverse")
    @Transactional
    void reverse(@AuthenticationPrincipal Long userId, @PathVariable long business, @PathVariable long id,
                 @PathVariable long paymentId) {
        access.require(business, userId, Access.Role.STAFF);
        Invoice invoice = invoices.lock(business, id);
        if (db.sql("update payments set reversed = true where business_id = ? and invoice_id = ? and id = ? "
                        + "and reversed = false")
                .params(business, id, paymentId).update() == 0) {
            throw ApiException.notFound("Payment");
        }
        access.audit(business, userId, "PAYMENT_REVERSED", "payment " + paymentId + " on " + invoice.number());
    }
}
