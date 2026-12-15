package app.cashflow.publicpage;

import app.cashflow.common.ApiException;
import app.cashflow.common.Db;
import app.cashflow.invoice.Invoice;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/** What a buyer sees from the link in a reminder. The long random token is the permission. */
@RestController
public class PublicController {

    private final Db db;

    public PublicController(Db db) {
        this.db = db;
    }

    @GetMapping("/api/health")
    Map<String, Object> health() {
        db.sql("select 1").query(Integer.class).single();
        return Map.of("status", "UP");
    }

    @GetMapping("/api/public/pay/{token}")
    Map<String, Object> pay(@PathVariable String token) {
        Invoice invoice = db.sql(Invoice.SELECT + "where i.pay_token = ?").params(token).query(Invoice::map)
                .optional().orElseThrow(() -> ApiException.notFound("Invoice"));
        // A link shows names and amounts to whoever holds it, so it ends once it has no use
        if (invoice.cancelled() || invoice.balance().signum() <= 0 && paidBefore(invoice.id(), db.today().minusDays(30))) {
            throw ApiException.notFound("Invoice");
        }
        record Seller(String name, String upi) {}
        Seller seller = db.sql("select legal_name, upi_id from businesses where id = ?")
                .params(invoice.businessId())
                .query((rs, i) -> new Seller(rs.getString(1), rs.getString(2))).single();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sellerName", seller.name());
        result.put("buyerName", invoice.buyerName());
        result.put("number", invoice.number());
        result.put("invoiceDate", invoice.invoiceDate());
        result.put("dueDate", invoice.dueDate());
        result.put("total", invoice.total());
        result.put("balance", invoice.balance());
        result.put("status", invoice.status(db.today()));
        boolean payable = invoice.balance().signum() > 0 && seller.upi() != null;
        result.put("upiId", payable ? seller.upi() : null);
        // The money goes from the buyer's UPI app straight to the seller
        result.put("upiLink", payable ? "upi://pay?pa=" + encode(seller.upi()) + "&pn=" + encode(seller.name())
                + "&am=" + invoice.balance().toPlainString() + "&cu=INR&tn=" + encode("Invoice " + invoice.number())
                : null);
        return result;
    }

    private boolean paidBefore(long invoiceId, LocalDate day) {
        return db.sql("select count(*) from payments where invoice_id = ? and reversed = false and received_on >= ?")
                .params(invoiceId, day).query(Integer.class).single() == 0;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
