package app.cashflow.excel;

import app.cashflow.business.Access;
import app.cashflow.buyer.BuyerDetails;
import app.cashflow.buyer.Buyers;
import app.cashflow.common.ApiException;
import app.cashflow.common.Db;
import app.cashflow.invoice.Invoice;
import app.cashflow.invoice.Invoices;
import app.cashflow.invoice.Ledger;
import app.cashflow.invoice.NewInvoice;
import jakarta.validation.Validator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Adds the buyers and invoices of a workbook. A preview does the very same work and then
 * undoes it, so what is shown is what saving will do. Nothing already saved is changed.
 */
@Service
public class ImportService {

    public enum Status { NEW, EXISTS, ERROR }

    public record Result(String sheet, int row, Status status, String label, String message,
                         LocalDate invoiceDate, LocalDate dueDate, BigDecimal balance) {}

    public record Report(boolean saved, int added, int existing, int problems, BigDecimal outstanding,
                         List<String> ignoredColumns, List<Result> rows) {}

    private static final Map<String, String> HEADINGS = Map.of(
            "name", "Name", "phone", "Mobile", "gstin", "GSTIN", "paymentDays", "Payment days",
            "number", "Invoice number", "description", "Description",
            "subtotal", "Amount before tax", "tax", "GST amount");

    private final Db db;
    private final Access access;
    private final Buyers buyers;
    private final Ledger ledger;
    private final Invoices invoices;
    private final Validator validator;
    private final TransactionTemplate transaction;

    public ImportService(Db db, Access access, Buyers buyers, Ledger ledger, Invoices invoices,
                         Validator validator, TransactionTemplate transaction) {
        this.db = db;
        this.access = access;
        this.buyers = buyers;
        this.ledger = ledger;
        this.invoices = invoices;
        this.validator = validator;
        this.transaction = transaction;
    }

    /** The caller checks that this user may add buyers and invoices. */
    Report run(long business, long userId, ExcelFile file, boolean save) {
        return transaction.execute(status -> {
            // One import at a time for a business, so a double tap cannot add a buyer twice
            db.sql("select id from businesses where id = ? for update").params(business).query(Long.class).single();
            Run run = new Run(business, userId);
            file.buyers().forEach(run::buyer);
            file.invoices().forEach(run::invoice);
            Report report = run.report(save, file.ignored());
            if (!save) {
                status.setRollbackOnly();
            } else if (report.added() > 0) {
                access.audit(business, userId, "SPREADSHEET_IMPORTED", report.added() + " rows");
            }
            return report;
        });
    }

    private final class Run {

        private final long business;
        private final long userId;
        private final List<Result> results = new ArrayList<>();
        /** Buyer name, ignoring case and spacing, to the ids that have it. */
        private final Map<String, List<Long>> known = new HashMap<>();
        /** Invoice number to a description of the saved invoice that has it. */
        private final Map<String, String> numbers = new HashMap<>();
        private final Set<String> buyersInFile = new HashSet<>();
        private final Set<String> failedBuyers = new HashSet<>();
        private final Set<String> numbersInFile = new HashSet<>();
        private BigDecimal outstanding = BigDecimal.ZERO;

        Run(long business, long userId) {
            this.business = business;
            this.userId = userId;
            db.sql("select id, name from buyers where business_id = ?").params(business)
                    .query((rs, i) -> Map.entry(rs.getString(2), rs.getLong(1))).list()
                    .forEach(e -> remember(e.getKey(), e.getValue()));
            invoices.all(business).forEach(i ->
                    numbers.put(i.number(), i.buyerName() + ", ₹" + i.total().toPlainString()));
        }

        private void remember(String name, long id) {
            known.computeIfAbsent(key(name), k -> new ArrayList<>()).add(id);
        }

        void buyer(ExcelFile.Line line) {
            String name = line.text("name");
            try {
                line.check();
                if (name.isEmpty()) {
                    throw ApiException.badRequest("Name is missing");
                }
                if (!buyersInFile.add(key(name))) {
                    throw ApiException.badRequest("This name is also on an earlier row");
                }
                if (known.containsKey(key(name))) {
                    add(Columns.BUYERS, line, Status.EXISTS, name, "Already in your buyers; not changed");
                    return;
                }
                BigDecimal days = line.amount("paymentdays", "Payment days");
                if (days != null && (days.stripTrailingZeros().scale() > 0 || days.signum() < 0
                        || days.compareTo(BigDecimal.valueOf(365)) > 0)) {
                    throw ApiException.badRequest("Payment days must be a whole number from 0 to 365");
                }
                BuyerDetails details = new BuyerDetails(name, line.text("mobile"), null,
                        line.text("gstin").toUpperCase(Locale.ROOT), language(line.text("language")),
                        yes(line.text("writtenagreement")), days == null ? null : days.intValue(), false);
                check(details);
                // A wrong mobile number throws before anything is written
                remember(name, buyers.add(business, userId, details));
                add(Columns.BUYERS, line, Status.NEW, name, null);
            } catch (ApiException e) {
                failedBuyers.add(key(name));
                add(Columns.BUYERS, line, Status.ERROR, name, e.getMessage());
            }
        }

        void invoice(ExcelFile.Line line) {
            String name = line.text("buyername");
            String number = line.text("invoicenumber");
            String label = number + " · " + name;
            try {
                line.check();
                if (name.isEmpty()) {
                    throw ApiException.badRequest("Buyer name is missing");
                }
                if (number.isEmpty()) {
                    throw ApiException.badRequest("Invoice number is missing");
                }
                if (!numbersInFile.add(number)) {
                    throw ApiException.badRequest("This invoice number is also on an earlier row");
                }
                if (numbers.containsKey(number)) {
                    add(Columns.INVOICES, line, Status.EXISTS, label,
                            "This number is already saved (" + numbers.get(number) + "); not changed");
                    return;
                }
                LocalDate invoiceDate = line.date("invoicedate", "Invoice date");
                if (invoiceDate == null) {
                    throw ApiException.badRequest("Invoice date is missing");
                }
                LocalDate deliveryDate = line.date("deliverydate", "Delivery date");
                BigDecimal subtotal = line.amount("amountbeforetax", "Amount before tax");
                if (subtotal == null) {
                    throw ApiException.badRequest("Amount before tax is missing");
                }
                BigDecimal tax = line.amount("gstamount", "GST amount");
                if (tax == null) {
                    tax = BigDecimal.ZERO.setScale(2);
                }

                // Everything is checked before anything is saved, so a bad row leaves nothing behind
                BigDecimal received = line.amount("amountreceived", "Amount received");
                LocalDate receivedOn = line.date("receivedon", "Received on");
                boolean paid = received != null && received.signum() != 0;
                if (paid) {
                    if (received.signum() < 0) {
                        throw ApiException.badRequest("Amount received cannot be negative");
                    }
                    if (receivedOn == null) {
                        throw ApiException.badRequest("Received on is missing for the amount received");
                    }
                    ledger.requirePlausible(receivedOn, "Received on");
                    if (received.compareTo(subtotal.add(tax)) > 0) {
                        throw ApiException.badRequest("Amount received is more than the invoice total");
                    }
                } else if (receivedOn != null) {
                    throw ApiException.badRequest("Amount received is missing for the date in Received on");
                }
                ledger.requirePlausible(invoiceDate, "Invoice date");
                if (deliveryDate != null) {
                    ledger.requirePlausible(deliveryDate, "Delivery date");
                }

                NewInvoice details = new NewInvoice(buyerId(name), number, invoiceDate, deliveryDate,
                        line.text("description"), subtotal, tax);
                check(details);
                long id = ledger.create(business, userId, details);
                if (paid) {
                    ledger.addPayment(business, userId, invoices.require(business, id), received, receivedOn,
                            "OTHER", "Excel import", "import-" + id);
                }
                Invoice saved = invoices.require(business, id);
                outstanding = outstanding.add(saved.balance());
                results.add(new Result(Columns.INVOICES, line.number(), Status.NEW, label, null,
                        saved.invoiceDate(), saved.dueDate(), saved.balance()));
            } catch (ApiException e) {
                add(Columns.INVOICES, line, Status.ERROR, label, e.getMessage());
            }
        }

        private long buyerId(String name) {
            List<Long> ids = known.get(key(name));
            if (ids == null) {
                throw ApiException.badRequest(failedBuyers.contains(key(name))
                        ? "Fix this buyer's row on the Buyers sheet first"
                        : "No buyer is called " + name + ". Add them on the Buyers sheet.");
            }
            if (ids.size() > 1) {
                throw ApiException.badRequest("Two of your buyers are called " + name + ". Rename one first.");
            }
            return ids.get(0);
        }

        private void add(String sheet, ExcelFile.Line line, Status status, String label, String message) {
            results.add(new Result(sheet, line.number(), status, label, message, null, null, null));
        }

        Report report(boolean saved, List<String> ignored) {
            return new Report(saved, count(Status.NEW), count(Status.EXISTS), count(Status.ERROR),
                    outstanding, ignored, results);
        }

        private int count(Status status) {
            return (int) results.stream().filter(r -> r.status() == status).count();
        }
    }

    /** The same limits as typing the details in. */
    private void check(Object details) {
        validator.validate(details).stream()
                .map(v -> HEADINGS.getOrDefault(v.getPropertyPath().toString(), v.getPropertyPath().toString())
                        + " " + v.getMessage())
                .sorted().findFirst()
                .ifPresent(message -> {
                    throw ApiException.badRequest(message);
                });
    }

    private static String key(String name) {
        return name.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static boolean yes(String text) {
        return switch (text.toLowerCase(Locale.ROOT)) {
            case "", "no", "n", "false", "0", "नहीं" -> false;
            case "yes", "y", "true", "1", "हाँ", "हां" -> true;
            default -> throw ApiException.badRequest("Written agreement must be Yes or No");
        };
    }

    private static String language(String text) {
        return switch (text.toLowerCase(Locale.ROOT)) {
            case "", "en", "english" -> "en";
            case "hi", "hindi", "हिन्दी", "हिंदी" -> "hi";
            default -> throw ApiException.badRequest("Language must be English or Hindi");
        };
    }
}
