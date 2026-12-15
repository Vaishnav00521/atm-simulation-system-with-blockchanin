package app.cashflow.dashboard;

import app.cashflow.business.Access;
import app.cashflow.common.Db;
import app.cashflow.config.AppProperties;
import app.cashflow.invoice.Invoice;
import app.cashflow.invoice.Invoices;
import app.cashflow.reminder.ReminderController;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class DashboardController {

    private final Db db;
    private final Access access;
    private final Invoices invoices;
    private final ReminderController reminders;
    private final AppProperties properties;

    public DashboardController(Db db, Access access, Invoices invoices, ReminderController reminders,
                               AppProperties properties) {
        this.db = db;
        this.access = access;
        this.invoices = invoices;
        this.reminders = reminders;
        this.properties = properties;
    }

    @GetMapping("/api/businesses/{business}/dashboard")
    Map<String, Object> dashboard(@AuthenticationPrincipal Long userId, @PathVariable long business) {
        access.require(business, userId, Access.Role.VIEWER);
        LocalDate today = db.today();
        BigDecimal owed = BigDecimal.ZERO, overdue = BigDecimal.ZERO, dueSoon = BigDecimal.ZERO;
        Map<String, BigDecimal> ageing = new LinkedHashMap<>();
        for (String bucket : List.of("notDue", "upTo30", "upTo60", "over60")) {
            ageing.put(bucket, BigDecimal.ZERO);
        }
        Map<String, BigDecimal> byBuyer = new LinkedHashMap<>();
        List<Invoice> all = invoices.all(business);
        for (Invoice i : all) {
            BigDecimal balance = i.balance();
            if (balance.signum() <= 0) {
                continue;
            }
            owed = owed.add(balance);
            byBuyer.merge(i.buyerName(), balance, BigDecimal::add);
            long late = i.daysOverdue(today);
            if (late > 0) {
                overdue = overdue.add(balance);
                ageing.merge(late <= 30 ? "upTo30" : late <= 60 ? "upTo60" : "over60", balance, BigDecimal::add);
            } else {
                ageing.merge("notDue", balance, BigDecimal::add);
                if (i.dueDate() != null && !i.dueDate().isAfter(today.plusDays(7))) {
                    dueSoon = dueSoon.add(balance);
                }
            }
        }
        var top = byBuyer.entrySet().stream()
                .sorted(Map.Entry.<String, BigDecimal>comparingByValue(Comparator.reverseOrder()))
                .limit(5)
                .map(e -> Map.of("buyerName", e.getKey(), "balance", e.getValue()))
                .toList();
        return Map.of("owed", owed, "overdue", overdue, "dueWithin7Days", dueSoon,
                "ageing", ageing, "topBuyers", top, "reminders", reminders.dueReminders(business, all),
                "features", Map.of("paymentRecord", properties.features().paymentRecord(),
                        "forecast", properties.features().forecast(),
                        "reminderPass", properties.features().reminderPass()));
    }
}
