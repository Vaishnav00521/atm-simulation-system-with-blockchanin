package app.cashflow.buyer;

import app.cashflow.business.Access;
import app.cashflow.common.Db;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/businesses/{business}/buyers")
public class BuyerController {

    private static final String SELECT = "select id as \"id\", name as \"name\", phone as \"phone\", "
            + "email as \"email\", gstin as \"gstin\", language as \"language\", "
            + "written_agreement as \"writtenAgreement\", payment_days as \"paymentDays\", "
            + "no_reminders as \"noReminders\" from buyers where business_id = ?";

    private final Db db;
    private final Access access;
    private final Buyers buyers;

    public BuyerController(Db db, Access access, Buyers buyers) {
        this.db = db;
        this.access = access;
        this.buyers = buyers;
    }

    @GetMapping
    List<Map<String, Object>> list(@AuthenticationPrincipal Long userId, @PathVariable long business) {
        access.require(business, userId, Access.Role.VIEWER);
        return db.sql(SELECT + " order by lower(name), id").params(business).query().listOfRows();
    }

    @PostMapping
    @Transactional
    Map<String, Object> add(@AuthenticationPrincipal Long userId, @PathVariable long business,
                            @Valid @RequestBody BuyerDetails b) {
        access.require(business, userId, Access.Role.STAFF);
        return Map.of("id", buyers.add(business, userId, b));
    }

    @PutMapping("/{id}")
    @Transactional
    void update(@AuthenticationPrincipal Long userId, @PathVariable long business, @PathVariable long id,
                @Valid @RequestBody BuyerDetails b) {
        access.require(business, userId, Access.Role.STAFF);
        buyers.update(business, userId, id, b);
    }
}
