package app.cashflow.dashboard;

import app.cashflow.business.Access;
import app.cashflow.buyer.PaymentRecord;
import app.cashflow.buyer.PaymentRecords;
import app.cashflow.common.ApiException;
import app.cashflow.common.Db;
import app.cashflow.config.AppProperties;
import app.cashflow.invoice.Invoice;
import app.cashflow.invoice.Invoices;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The 12-week estimate of money coming in, from this business's own invoices and payments. */
@RestController
public class ForecastController {

    private final Db db;
    private final Access access;
    private final Invoices invoices;
    private final PaymentRecords records;
    private final AppProperties properties;

    public ForecastController(Db db, Access access, Invoices invoices, PaymentRecords records,
                              AppProperties properties) {
        this.db = db;
        this.access = access;
        this.invoices = invoices;
        this.records = records;
        this.properties = properties;
    }

    @GetMapping("/api/businesses/{business}/forecast")
    Map<String, Object> forecast(@AuthenticationPrincipal Long userId, @PathVariable long business) {
        access.require(business, userId, Access.Role.VIEWER);
        if (!properties.features().forecast()) {
            throw ApiException.notFound("Forecast");
        }
        List<Invoice> all = invoices.all(business);
        Map<Long, PaymentRecord> byBuyer = properties.features().paymentRecord()
                ? records.byBuyer(business, all) : Map.of();
        List<Forecast.Open> open = new ArrayList<>();
        for (Invoice invoice : all) {
            if (invoice.balance().signum() > 0) {
                PaymentRecord record = byBuyer.get(invoice.buyerId());
                open.add(new Forecast.Open(invoice.balance(), invoice.dueDate(),
                        record == null ? null : record.typicalDelayDays()));
            }
        }
        Forecast.Result result = Forecast.of(db.today(), open);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("estimate", true);
        body.put("weeks", result.weeks());
        body.put("later", result.later());
        body.put("laterInvoices", result.laterInvoices());
        body.put("notPlaced", result.notPlaced());
        body.put("notPlacedInvoices", result.notPlacedInvoices());
        body.put("total", result.total());
        return body;
    }
}
