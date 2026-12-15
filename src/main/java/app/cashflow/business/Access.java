package app.cashflow.business;

import app.cashflow.common.ApiException;
import app.cashflow.common.Db;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Who may do what in a business. Every endpoint under /api/businesses/{id} calls this
 * first, and every query after it is limited to that business id.
 */
@Component
public class Access {

    public enum Role { VIEWER, STAFF, OWNER }

    private final Db db;

    public Access(Db db) {
        this.db = db;
    }

    public Role require(long businessId, long userId, Role needed) {
        Role role = db.sql("select role from memberships where business_id = ? and user_id = ? and accepted")
                .params(businessId, userId).query(String.class).optional().map(Role::valueOf)
                // Someone else's business looks the same as one that does not exist
                .orElseThrow(() -> ApiException.notFound("Business"));
        if (role.compareTo(needed) < 0) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Your role does not allow this");
        }
        return role;
    }

    public void audit(long businessId, long userId, String action, String details) {
        String shortened = details == null || details.length() <= 500 ? details : details.substring(0, 500);
        db.sql("insert into audit_events (business_id, user_id, action, details, at) values (?, ?, ?, ?, ?)")
                .params(businessId, userId, action, shortened, db.now()).update();
    }
}
