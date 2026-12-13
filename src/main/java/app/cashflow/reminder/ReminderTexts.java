package app.cashflow.reminder;

import app.cashflow.rules.PaymentRules;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The words sent to buyers, in English and Hindi. A lawyer and CA should approve them
 * before launch, and a native speaker should check the Hindi.
 */
final class ReminderTexts {

    record Facts(String buyer, String seller, String number, BigDecimal balance, LocalDate dueDate,
                 boolean overdue, long daysOverdue, PaymentRules.Reason reason, boolean lawApplies, String link) {}

    private ReminderTexts() {}

    static String write(Facts f, String language, boolean mayMentionLaw) {
        boolean hindi = "hi".equals(language);
        String amount = "₹" + NumberFormat.getNumberInstance(Locale.of("en", "IN")).format(f.balance());
        String due = f.dueDate().format(DateTimeFormatter.ofPattern("d MMMM yyyy",
                hindi ? Locale.of("hi", "IN") : Locale.ENGLISH));
        String text;
        if (hindi) {
            text = f.overdue()
                    ? "नमस्ते %s,\nइनवॉइस %s का %s का भुगतान %s को देय था और अब %d दिन से बकाया है। कृपया जल्द भुगतान करें।"
                    .formatted(f.buyer(), f.number(), amount, due, f.daysOverdue())
                    : "नमस्ते %s,\nयाद दिलाना था कि इनवॉइस %s का %s का भुगतान %s तक देय है।"
                    .formatted(f.buyer(), f.number(), amount, due);
        } else {
            text = f.overdue()
                    ? "Dear %s,\nPayment of %s for invoice %s was due on %s and is now %d days overdue. Kindly pay at the earliest."
                    .formatted(f.buyer(), amount, f.number(), due, f.daysOverdue())
                    : "Dear %s,\nA gentle reminder that payment of %s for invoice %s is due on %s."
                    .formatted(f.buyer(), amount, f.number(), due);
        }
        // The law is only quoted once a CA has confirmed the rules, and only where it applies
        if (mayMentionLaw && f.lawApplies() && f.overdue()) {
            text += hindi
                    ? "\nहम उद्यम में पंजीकृत सूक्ष्म/लघु इकाई हैं। MSMED अधिनियम के तहत देर से भुगतान पर ब्याज देय होता है।"
                    : "\nWe are a Udyam-registered micro/small enterprise. Under the MSMED Act, interest is payable on late payments.";
        }
        text += "\n" + (hindi ? "विवरण और भुगतान: " : "Details and payment: ") + f.link();
        return text + "\n" + (hindi ? "धन्यवाद,\n" : "Thank you,\n") + f.seller();
    }
}
