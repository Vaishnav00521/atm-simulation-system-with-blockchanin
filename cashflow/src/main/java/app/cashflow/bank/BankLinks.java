package app.cashflow.bank;

import app.cashflow.business.Access;
import app.cashflow.common.ApiException;
import app.cashflow.common.Db;
import app.cashflow.config.AppProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * A business's link to a Demo Bank account: entered with the one-time code the person made in the
 * bank, and ended by either side. Only the owner of a business may enter or end it, and another
 * business's link is not found.
 */
@Service
public class BankLinks {

    private static final Logger log = LoggerFactory.getLogger(BankLinks.class);

    public record Active(UUID id, long businessId, List<String> scopes) {}

    public record View(boolean linked, String state, List<String> scopes, OffsetDateTime connectedAt,
                       OffsetDateTime lastEventAt) {}

    private final Db db;
    private final Access access;
    private final BankClient bank;
    private final AppProperties.Integration properties;
    private final ObjectMapper json;

    public BankLinks(Db db, Access access, BankClient bank, AppProperties properties, ObjectMapper json) {
        this.db = db;
        this.access = access;
        this.bank = bank;
        this.properties = properties.integration();
        this.json = json;
    }

    public void requireOn() {
        if (!properties.enabled()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "This feature is switched off.");
        }
    }

    // ---- The owner's calls ------------------------------------------------------------------

    public View view(long userId, long businessId) {
        requireOn();
        access.require(businessId, userId, Access.Role.VIEWER);
        return current(businessId).map(this::view).orElse(new View(false, null, List.of(), null, null));
    }

    /** Enters the code the person made in the bank. */
    public View connect(long userId, long businessId, String code) {
        requireOn();
        access.require(businessId, userId, Access.Role.OWNER);
        if (!properties.configured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "The connection is not set up on this server yet.");
        }
        if (current(businessId).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "This business is already connected. Disconnect it first.");
        }
        BankClient.Reply reply = bank.call("POST", "/api/v1/service/links/redeem",
                json.createObjectNode().put("code", code == null ? "" : code.trim()).put("businessId", businessId)
                        .toString());
        if (reply.status() == 404) {
            // A wrong, used or expired code: the bank does not say which, and neither do we
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "That code was not accepted. A code works once and for ten minutes: make a new one in the bank.");
        }
        if (reply.status() == 429) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many tries. Wait a little and try again.");
        }
        if (!reply.ok()) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "The bank did not answer. Try again in a moment.");
        }
        UUID linkId;
        List<String> scopes = new ArrayList<>();
        try {
            JsonNode answer = json.readTree(reply.body());
            linkId = UUID.fromString(answer.path("linkId").asText());
            answer.path("scopes").forEach(scope -> scopes.add(scope.asText()));
        } catch (Exception malformed) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "The bank's answer was not understood.");
        }
        try {
            db.sql("""
                            insert into bank_links (id, business_id, state, scopes, connected_at)
                            values (?, ?, 'CONNECTED', ?, ?)""")
                    .params(linkId, businessId, String.join(",", scopes.stream().sorted().toList()), db.now())
                    .update();
        } catch (DuplicateKeyException known) {
            throw new ApiException(HttpStatus.CONFLICT, "This link is already in use.");
        }
        access.audit(businessId, userId, "BANK_LINKED", "Link " + linkId);
        log.info("Bank linked: linkId={} businessId={}", linkId, businessId);
        return view(current(businessId).orElseThrow());
    }

    public void disconnect(long userId, long businessId) {
        requireOn();
        access.require(businessId, userId, Access.Role.OWNER);
        Active link = current(businessId).orElseThrow(() -> ApiException.notFound("Bank link"));
        end(link.id());
        access.audit(businessId, userId, "BANK_UNLINKED", "Link " + link.id());
        // Tell the bank, so that it stops sending. If it cannot be told, the link still ends here:
        // anything it sends meanwhile is refused as an unknown link
        if (properties.configured()) {
            BankClient.Reply reply = bank.call("POST", "/api/v1/service/links/" + link.id() + "/disconnect", null);
            if (!reply.ok()) {
                log.warn("The bank was not told of a disconnect: linkId={} status={}", link.id(), reply.status());
            }
        }
    }

    // ---- The bank's calls -------------------------------------------------------------------

    /** The bank ended it. Repeating this changes nothing. */
    public void disconnectedByBank(UUID linkId) {
        known(linkId);
        end(linkId);
    }

    // ---- Shared -------------------------------------------------------------------------------

    /** A link that has not been disconnected, by its id. */
    public Optional<Active> active(UUID linkId) {
        return db.sql("select id, business_id, scopes from bank_links where id = ? and state = 'CONNECTED'")
                .params(linkId).query((rs, n) -> new Active(rs.getObject("id", UUID.class), rs.getLong("business_id"),
                        List.of(rs.getString("scopes").split(","))))
                .optional();
    }

    /** Any link we have ever held, ended or not; unknown ids are not found. */
    void known(UUID linkId) {
        if (db.sql("select count(*) from bank_links where id = ?").params(linkId).query(Long.class).single() == 0) {
            throw ApiException.notFound("Link");
        }
    }

    private Optional<Active> current(long businessId) {
        return db.sql("select id, business_id, scopes from bank_links where business_id = ? and state = 'CONNECTED'")
                .params(businessId).query((rs, n) -> new Active(rs.getObject("id", UUID.class),
                        rs.getLong("business_id"), List.of(rs.getString("scopes").split(","))))
                .optional();
    }

    private void end(UUID linkId) {
        db.sql("update bank_links set state = 'DISCONNECTED', disconnected_at = ? where id = ? and state = 'CONNECTED'")
                .params(db.now(), linkId).update();
    }

    private View view(Active link) {
        OffsetDateTime connectedAt = db.sql("select connected_at from bank_links where id = ?").params(link.id())
                .query((rs, n) -> rs.getObject("connected_at", OffsetDateTime.class)).single();
        OffsetDateTime lastEvent = db.sql("select max(received_at) from bank_events where link_id = ?")
                .params(link.id()).query((rs, n) -> rs.getObject(1, OffsetDateTime.class)).optional().orElse(null);
        return new View(true, "CONNECTED", link.scopes(), connectedAt, lastEvent);
    }
}
