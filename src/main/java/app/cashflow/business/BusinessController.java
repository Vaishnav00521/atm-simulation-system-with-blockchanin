package app.cashflow.business;

import app.cashflow.auth.Phones;
import app.cashflow.common.ApiException;
import app.cashflow.common.Db;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Objects;

@RestController
@RequestMapping("/api/businesses")
public class BusinessController {

    public record Details(
            @NotBlank @Size(max = 150) String legalName,
            @Size(max = 30) String udyamNumber,
            @NotNull @Pattern(regexp = "MICRO|SMALL|MEDIUM") String udyamCategory,
            @NotNull @Pattern(regexp = "MANUFACTURING|SERVICES|TRADING") String activity,
            @Pattern(regexp = "|\\d{2}[A-Z0-9]{13}", message = "is not a 15-character GSTIN") String gstin,
            @Size(max = 100) @Pattern(regexp = "|[A-Za-z0-9._-]{2,}@[A-Za-z0-9.-]{2,}",
                    message = "looks wrong: a UPI ID is like name@bank") String upiId) {}

    record Member(@NotBlank String phone, @NotNull @Pattern(regexp = "STAFF|VIEWER|OWNER") String role) {}

    private final Db db;
    private final Access access;

    public BusinessController(Db db, Access access) {
        this.db = db;
        this.access = access;
    }

    @GetMapping
    List<Map<String, Object>> mine(@AuthenticationPrincipal Long userId) {
        return db.sql("select b.id, b.legal_name as \"legalName\", m.role as \"role\" from businesses b "
                        + "join memberships m on m.business_id = b.id where m.user_id = ? and m.accepted "
                        + "order by b.id")
                .params(userId).query().listOfRows();
    }

    @GetMapping("/invitations")
    List<Map<String, Object>> invitations(@AuthenticationPrincipal Long userId) {
        return db.sql("select b.id, b.legal_name as \"legalName\", m.role as \"role\" from businesses b "
                        + "join memberships m on m.business_id = b.id where m.user_id = ? and not m.accepted "
                        + "order by b.id")
                .params(userId).query().listOfRows();
    }

    @PostMapping("/{id}/accept")
    @Transactional
    void accept(@AuthenticationPrincipal Long userId, @PathVariable long id) {
        if (db.sql("update memberships set accepted = true where business_id = ? and user_id = ? and not accepted")
                .params(id, userId).update() == 0) {
            throw ApiException.notFound("Invitation");
        }
        access.audit(id, userId, "INVITATION_ACCEPTED", null);
    }

    /** Leaving a business, or saying no to an invitation. */
    @DeleteMapping("/{id}/membership")
    @Transactional
    void leave(@AuthenticationPrincipal Long userId, @PathVariable long id) {
        // One at a time for a business, or two owners could each see the other and both go
        db.sql("select id from businesses where id = ? for update").params(id).query().listOfRows();
        boolean onlyOwner = db.sql("select count(*) from memberships m where m.business_id = ? and m.user_id = ? "
                        + "and m.role = 'OWNER' and m.accepted and not exists (select 1 from memberships o "
                        + "where o.business_id = m.business_id and o.role = 'OWNER' and o.accepted "
                        + "and o.user_id <> m.user_id)")
                .params(id, userId).query(Integer.class).single() > 0;
        if (onlyOwner) {
            throw ApiException.badRequest("You are the only owner. Delete the business or add another owner first.");
        }
        if (db.sql("delete from memberships where business_id = ? and user_id = ?").params(id, userId).update() == 0) {
            throw ApiException.notFound("Business");
        }
        access.audit(id, userId, "MEMBER_LEFT", null);
    }

    record Confirmation(@NotBlank String legalName) {}

    /** Everything the business stored goes. The name is asked for, so it cannot happen by a slip. */
    @DeleteMapping("/{id}")
    @Transactional
    void delete(@AuthenticationPrincipal Long userId, @PathVariable long id,
                @Valid @RequestBody Confirmation confirmation) {
        access.require(id, userId, Access.Role.OWNER);
        String name = db.sql("select legal_name from businesses where id = ?").params(id).query(String.class).single();
        if (!name.equals(confirmation.legalName().trim())) {
            throw ApiException.badRequest("Type the business name exactly to delete it");
        }
        // Children first
        for (String table : new String[] {"reminders", "payments", "invoices", "buyers", "audit_events",
                "memberships"}) {
            db.sql("delete from " + table + " where business_id = ?").params(id).update();
        }
        db.sql("delete from businesses where id = ?").params(id).update();
    }

    @PostMapping
    @Transactional
    Map<String, Object> create(@AuthenticationPrincipal Long userId, @Valid @RequestBody Details d) {
        // Counts what this person set up, not memberships: others can add you to theirs
        Integer created = db.sql("select count(*) from audit_events where user_id = ? and action = 'BUSINESS_CREATED'")
                .params(userId).query(Integer.class).single();
        if (created >= 20) {
            throw ApiException.badRequest("You have set up the maximum number of businesses");
        }
        long id = db.insert("insert into businesses (legal_name, udyam_number, udyam_category, activity, gstin, "
                        + "upi_id, created_at) values (?, ?, ?, ?, ?, ?, ?)",
                d.legalName().trim(), blankToNull(d.udyamNumber()), d.udyamCategory(), d.activity(),
                blankToNull(d.gstin()), blankToNull(d.upiId()), db.now());
        db.sql("insert into memberships (business_id, user_id, role) values (?, ?, 'OWNER')")
                .params(id, userId).update();
        access.audit(id, userId, "BUSINESS_CREATED", d.legalName());
        return Map.of("id", id);
    }

    @GetMapping("/{id}")
    Map<String, Object> one(@AuthenticationPrincipal Long userId, @PathVariable long id) {
        Access.Role role = access.require(id, userId, Access.Role.VIEWER);
        Map<String, Object> business = db.sql("select id, legal_name as \"legalName\", udyam_number as \"udyamNumber\", "
                        + "udyam_category as \"udyamCategory\", activity as \"activity\", gstin as \"gstin\", "
                        + "upi_id as \"upiId\" from businesses where id = ?")
                .params(id).query().singleRow();
        business.put("role", role.name());
        return business;
    }

    @PutMapping("/{id}")
    @Transactional
    void update(@AuthenticationPrincipal Long userId, @PathVariable long id, @Valid @RequestBody Details d) {
        access.require(id, userId, Access.Role.OWNER);
        String oldUpi = db.sql("select upi_id from businesses where id = ?").params(id)
                .query((rs, i) -> rs.getString(1)).list().get(0);
        String upi = blankToNull(d.upiId());
        db.sql("update businesses set legal_name = ?, udyam_number = ?, udyam_category = ?, activity = ?, "
                        + "gstin = ?, upi_id = ? where id = ?")
                .params(d.legalName().trim(), blankToNull(d.udyamNumber()), d.udyamCategory(), d.activity(),
                        blankToNull(d.gstin()), upi, id)
                .update();
        access.audit(id, userId, "BUSINESS_UPDATED", d.legalName());
        if (!Objects.equals(oldUpi, upi)) {
            // Changing where the money goes is a common fraud, so it is recorded on its own
            access.audit(id, userId, "UPI_ID_CHANGED", "from " + oldUpi + " to " + upi);
        }
    }

    @GetMapping("/{id}/members")
    List<Map<String, Object>> members(@AuthenticationPrincipal Long userId, @PathVariable long id) {
        access.require(id, userId, Access.Role.OWNER);
        return db.sql("select u.id as \"userId\", u.phone as \"phone\", m.role as \"role\", m.accepted as \"accepted\" "
                        + "from memberships m "
                        + "join users u on u.id = m.user_id where m.business_id = ? order by u.id")
                .params(id).query().listOfRows();
    }

    @PostMapping("/{id}/members")
    @Transactional
    void addMember(@AuthenticationPrincipal Long userId, @PathVariable long id, @Valid @RequestBody Member m) {
        access.require(id, userId, Access.Role.OWNER);
        String phone = Phones.normalise(m.phone());
        long member = db.sql("select id from users where phone = ?").params(phone).query(Long.class).optional()
                .orElseGet(() -> db.insert("insert into users (phone, created_at) values (?, ?)", phone, db.now()));
        Integer exists = db.sql("select count(*) from memberships where business_id = ? and user_id = ?")
                .params(id, member).query(Integer.class).single();
        if (exists > 0) {
            throw ApiException.badRequest("That person is already a member");
        }
        db.sql("insert into memberships (business_id, user_id, role, accepted) values (?, ?, ?, false)")
                .params(id, member, m.role()).update();
        access.audit(id, userId, "MEMBER_ADDED", phone + " as " + m.role());
    }

    @DeleteMapping("/{id}/members/{memberId}")
    @Transactional
    void removeMember(@AuthenticationPrincipal Long userId, @PathVariable long id, @PathVariable long memberId) {
        access.require(id, userId, Access.Role.OWNER);
        if (memberId == userId) {
            throw ApiException.badRequest("You cannot remove yourself");
        }
        if (db.sql("delete from memberships where business_id = ? and user_id = ?")
                .params(id, memberId).update() == 0) {
            throw ApiException.notFound("Member");
        }
        access.audit(id, userId, "MEMBER_REMOVED", "user " + memberId);
    }

    /** Everything the business has stored, for the owner to keep or take elsewhere. */
    @GetMapping("/{id}/export")
    Map<String, Object> export(@AuthenticationPrincipal Long userId, @PathVariable long id) {
        access.require(id, userId, Access.Role.OWNER);
        access.audit(id, userId, "DATA_EXPORTED", null);
        return Map.of(
                "business", rows("select * from businesses where id = ?", id),
                "buyers", rows("select * from buyers where business_id = ?", id),
                "invoices", rows("select * from invoices where business_id = ?", id),
                "payments", rows("select * from payments where business_id = ?", id),
                "reminders", rows("select * from reminders where business_id = ?", id),
                "audit", rows("select * from audit_events where business_id = ?", id));
    }

    private List<Map<String, Object>> rows(String sql, long id) {
        return db.sql(sql).params(id).query().listOfRows();
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
