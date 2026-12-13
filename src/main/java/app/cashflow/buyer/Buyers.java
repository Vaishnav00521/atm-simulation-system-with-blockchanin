package app.cashflow.buyer;

import app.cashflow.auth.Phones;
import app.cashflow.business.Access;
import app.cashflow.common.ApiException;
import app.cashflow.common.Db;
import org.springframework.stereotype.Component;

/** Saving buyers. Callers check access and hold the transaction. */
@Component
public class Buyers {

    private final Db db;
    private final Access access;

    public Buyers(Db db, Access access) {
        this.db = db;
        this.access = access;
    }

    public long add(long business, long userId, BuyerDetails b) {
        long id = db.insert("insert into buyers (business_id, name, phone, email, gstin, language, "
                        + "written_agreement, payment_days, no_reminders, created_at) "
                        + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                business, b.name().trim(), phone(b), blank(b.email()), blank(b.gstin()), language(b),
                b.writtenAgreement(), b.paymentDays(), b.noReminders(), db.now());
        access.audit(business, userId, "BUYER_ADDED", b.name());
        return id;
    }

    public void update(long business, long userId, long id, BuyerDetails b) {
        int changed = db.sql("update buyers set name = ?, phone = ?, email = ?, gstin = ?, language = ?, "
                        + "written_agreement = ?, payment_days = ?, no_reminders = ? "
                        + "where business_id = ? and id = ?")
                .params(b.name().trim(), phone(b), blank(b.email()), blank(b.gstin()), language(b),
                        b.writtenAgreement(), b.paymentDays(), b.noReminders(), business, id)
                .update();
        if (changed == 0) {
            throw ApiException.notFound("Buyer");
        }
        access.audit(business, userId, "BUYER_UPDATED", b.name());
    }

    private static String phone(BuyerDetails b) {
        return b.phone() == null || b.phone().isBlank() ? null : Phones.normalise(b.phone());
    }

    private static String language(BuyerDetails b) {
        return b.language() == null ? "en" : b.language();
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
