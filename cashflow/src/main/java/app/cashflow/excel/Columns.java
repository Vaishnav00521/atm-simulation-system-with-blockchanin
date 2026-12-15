package app.cashflow.excel;

import java.util.List;
import java.util.Map;

/** The columns of the template. The template and the reader both use this list, so they agree. */
final class Columns {

    enum Kind { TEXT, DATE, AMOUNT }

    record Column(String key, String header, Kind kind, boolean required) {}

    static final String BUYERS = "Buyers";
    static final String INVOICES = "Invoices";

    static final List<Column> BUYER = List.of(
            new Column("name", "Name", Kind.TEXT, true),
            new Column("mobile", "Mobile", Kind.TEXT, false),
            new Column("gstin", "GSTIN", Kind.TEXT, false),
            new Column("language", "Language", Kind.TEXT, false),
            new Column("writtenagreement", "Written agreement", Kind.TEXT, false),
            new Column("paymentdays", "Payment days", Kind.TEXT, false));

    static final List<Column> INVOICE = List.of(
            new Column("buyername", "Buyer name", Kind.TEXT, true),
            new Column("invoicenumber", "Invoice number", Kind.TEXT, true),
            new Column("invoicedate", "Invoice date", Kind.DATE, true),
            new Column("deliverydate", "Delivery date", Kind.DATE, false),
            new Column("description", "Description", Kind.TEXT, false),
            new Column("amountbeforetax", "Amount before tax", Kind.AMOUNT, true),
            new Column("gstamount", "GST amount", Kind.AMOUNT, false),
            new Column("amountreceived", "Amount received", Kind.AMOUNT, false),
            new Column("receivedon", "Received on", Kind.DATE, false));

    /** Other headings people are likely to type. */
    static final Map<String, String> ALIASES = Map.of(
            "buyer", "buyername", "phone", "mobile", "mobilenumber", "mobile",
            "invoiceno", "invoicenumber", "gst", "gstamount", "amount", "amountbeforetax");

    private Columns() {}
}
