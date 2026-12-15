package app.cashflow.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import app.cashflow.common.ApiException;
import app.cashflow.common.Db;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Deleting your own account. */
@RestController
public class AccountController {

    private static final Logger log = LoggerFactory.getLogger(AccountController.class);

    private final Db db;

    public AccountController(Db db) {
        this.db = db;
    }

    /**
     * Removes what identifies the person. The bare row stays, because other businesses'
     * payments and history point at it.
     */
    @DeleteMapping("/api/account")
    @Transactional
    void delete(@AuthenticationPrincipal Long userId) {
        // Held until the end, so that two owners cannot each see the other and both go
        db.sql("select id from businesses where id in (select business_id from memberships where user_id = ?) "
                + "order by id for update").params(userId).query().listOfRows();
        List<String> stranded = db.sql("select b.legal_name from businesses b join memberships m "
                        + "on m.business_id = b.id where m.user_id = ? and m.role = 'OWNER' and m.accepted "
                        + "and not exists (select 1 from memberships o where o.business_id = b.id "
                        + "and o.role = 'OWNER' and o.accepted and o.user_id <> m.user_id)")
                .params(userId).query(String.class).list();
        if (!stranded.isEmpty()) {
            throw ApiException.badRequest("You are the only owner of " + String.join(", ", stranded)
                    + ". Delete it or add another owner first.");
        }
        String phone = db.sql("select phone from users where id = ?").params(userId).query(String.class).single();
        db.sql("update audit_events set details = replace(details, ?, '(deleted)') where details like ?")
                .params(phone, "%" + phone + "%").update();
        db.sql("delete from otp_codes where phone = ?").params(phone).update();
        db.sql("delete from sessions where user_id = ?").params(userId).update();
        db.sql("delete from memberships where user_id = ?").params(userId).update();
        db.sql("update users set phone = ?, name = null where id = ?").params("x" + userId, userId).update();
        log.info("User {} deleted their account", userId);
    }
}
