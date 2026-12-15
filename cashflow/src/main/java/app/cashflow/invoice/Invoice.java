package app.cashflow.invoice;

import app.cashflow.rules.PaymentRules;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;

/** An invoice with what has been received against it. */
public record Invoice(
        long id, long businessId, long buyerId, String buyerName, String number,
        LocalDate invoiceDate, LocalDate deliveryDate, String description,
        BigDecimal subtotal, BigDecimal tax, BigDecimal total, BigDecimal paid,
        boolean writtenAgreement, Integer paymentDays,
        LocalDate objectedOn, LocalDate objectionRemovedOn,
        LocalDate dueDate, PaymentRules.Reason reason, String ruleVersion,
        String payToken, boolean cancelled) {

    /** Use with a WHERE clause; the columns match {@link #map}. */
    public static final String SELECT = "select i.*, b.name as buyer_name, "
            + "coalesce((select sum(p.amount) from payments p where p.invoice_id = i.id and p.reversed = false), 0) "
            + "as paid from invoices i join buyers b on b.id = i.buyer_id ";

    public static Invoice map(ResultSet rs, int row) throws SQLException {
        return new Invoice(rs.getLong("id"), rs.getLong("business_id"), rs.getLong("buyer_id"),
                rs.getString("buyer_name"), rs.getString("number"),
                rs.getObject("invoice_date", LocalDate.class), rs.getObject("delivery_date", LocalDate.class),
                rs.getString("description"), rs.getBigDecimal("subtotal"), rs.getBigDecimal("tax"),
                rs.getBigDecimal("total"), rs.getBigDecimal("paid").setScale(2),
                rs.getBoolean("written_agreement"), rs.getObject("payment_days", Integer.class),
                rs.getObject("objected_on", LocalDate.class),
                rs.getObject("objection_removed_on", LocalDate.class),
                rs.getObject("due_date", LocalDate.class),
                PaymentRules.Reason.valueOf(rs.getString("reason")), rs.getString("rule_version"),
                rs.getString("pay_token"), rs.getBoolean("cancelled"));
    }

    public BigDecimal balance() {
        return cancelled ? BigDecimal.ZERO.setScale(2) : total.subtract(paid);
    }

    public String status(LocalDate today) {
        if (cancelled) {
            return "CANCELLED";
        }
        if (balance().signum() <= 0) {
            return "PAID";
        }
        if (dueDate == null) {
            return "ON_HOLD";
        }
        return today.isAfter(dueDate) ? "OVERDUE" : "OPEN";
    }

    public long daysOverdue(LocalDate today) {
        return "OVERDUE".equals(status(today)) ? dueDate.until(today, java.time.temporal.ChronoUnit.DAYS) : 0;
    }

    public boolean lawApplies() {
        return new PaymentRules.Assessment(reason, dueDate).lawApplies();
    }
}
