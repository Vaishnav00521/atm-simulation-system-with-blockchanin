package com.global.atm_blockchain.integration;

import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.audit.AuditLogService;
import com.global.atm_blockchain.auth.Approvals;
import com.global.atm_blockchain.common.ApiException;
import com.global.atm_blockchain.config.properties.IntegrationProperties;
import com.global.atm_blockchain.ledger.LedgerRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A person's link to a business in the Cashflow Platform: making it with consent, finishing it with
 * the one-time code, pausing, ending. Whose link it is comes from the signed-in person only; another
 * person's link is not found.
 */
@Service
public class IntegrationLinks {

    private static final Logger log = LoggerFactory.getLogger(IntegrationLinks.class);

    /** Letters and digits that cannot be mistaken for each other when read aloud or typed. */
    private static final char[] CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789".toCharArray();
    private static final int CODE_LENGTH = 8;
    static final Duration CODE_LIFETIME = Duration.ofMinutes(10);
    private static final Pattern CODE = Pattern.compile("[A-Z0-9]{" + CODE_LENGTH + "}");
    private static final Set<String> SCOPES = Set.of("TRANSACTIONS", "BALANCE");
    private static final SecureRandom RANDOM = new SecureRandom();

    public record Counts(long delivered, long retrying, long failed) {}

    public record Link(UUID linkId, String state, List<String> scopes, Instant connectedAt, Instant lastSyncAt,
                       Counts counts, String problem) {}

    public record LinkingCode(UUID linkId, String code, Instant expiresAt) {}

    public record ConsentRequest(List<String> scopes, String consentVersion) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate inTransaction;
    private final IntegrationProperties properties;
    private final Approvals approvals;
    private final AuditLogService audit;
    private final PeerClient peer;
    private final ApplicationEventPublisher events;

    public IntegrationLinks(DataSource dataSource, PlatformTransactionManager transactionManager,
                            IntegrationProperties properties, Approvals approvals, AuditLogService audit,
                            PeerClient peer, ApplicationEventPublisher events) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.inTransaction = new TransactionTemplate(transactionManager);
        this.properties = properties;
        this.approvals = approvals;
        this.audit = audit;
        this.peer = peer;
        this.events = events;
    }

    /** For every endpoint: switched off, it is as if it did not exist. */
    public void requireOn() {
        if (!properties.enabled()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "This feature is switched off.");
        }
    }

    /** For what needs the other service: on, but not set up, it cannot work yet. */
    public void requireConfigured() {
        requireOn();
        if (!properties.configured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "The connection is not set up on this server yet.");
        }
    }

    // ---- The person's own calls ---------------------------------------------------------------

    public LinkingCode create(User user, ConsentRequest consent, String approvalId, String ip) {
        requireConfigured();
        String scopes = checkedScopes(consent);
        String version = consent.consentVersion() == null ? "" : consent.consentVersion().trim();
        if (version.isEmpty() || version.length() > 32) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "consentVersion: is required");
        }
        LinkingCode made;
        try {
            made = inTransaction.execute(status -> {
                // A code nobody used in time is simply over; it must not stop a new one
                jdbc.update("""
                        update integration_links set state = 'DISCONNECTED', code_hash = null, code_expires_at = null
                        where user_id = ? and state = 'PENDING' and code_expires_at <= now()""", user.getId());
                if (hasOpenLink(user.getId())) {
                    throw new ApiException(HttpStatus.CONFLICT,
                            "You already have a connection. Disconnect it before making another.");
                }
                // Sharing data starts here, so it takes the same proof as other security changes
                approvals.consume(user, Approvals.Terms.SECURITY_CHANGE, approvalId, null);
                UUID id = UUID.randomUUID();
                String code = newCode();
                Instant expires = Instant.now().plus(CODE_LIFETIME);
                jdbc.update("""
                                insert into integration_links (id, user_id, state, scopes, consent_version, code_hash,
                                                               code_expires_at)
                                values (?, ?, 'PENDING', ?, ?, ?, ?)""",
                        id, user.getId(), scopes, version, hash(code), java.sql.Timestamp.from(expires));
                return new LinkingCode(id, code, expires);
            });
        } catch (DuplicateKeyException twoAtOnce) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "You already have a connection. Disconnect it before making another.");
        }
        audit.logSuccess(user.getUsername(), "INTEGRATION_LINK_CREATED", "Consent given to share: " + scopes, ip);
        events.publishEvent(new IntegrationChanged(user.getUsername(), "LINK_CREATED"));
        return made;
    }

    public List<Link> list(User user) {
        requireOn();
        return jdbc.query(SELECT_LINK + """
                where l.user_id = ?
                  and not (l.state = 'DISCONNECTED' and l.connected_at is null)
                  and not (l.state = 'PENDING' and l.code_expires_at <= now())
                order by l.created_at desc""", (row, n) -> link(row), user.getId());
    }

    public Link get(User user, UUID linkId) {
        requireOn();
        return jdbc.query(SELECT_LINK + "where l.user_id = ? and l.id = ?", (row, n) -> link(row),
                user.getId(), linkId).stream().findFirst().orElseThrow(IntegrationLinks::notFound);
    }

    /** While paused nothing is sent; events are still recorded and go out on resume. */
    public Link setPaused(User user, UUID linkId, boolean paused, String ip) {
        requireOn();
        int changed = paused
                ? jdbc.update("""
                        update integration_links set state = 'PAUSED', paused_at = now()
                        where id = ? and user_id = ? and state in ('CONNECTED', 'ERROR')""", linkId, user.getId())
                : jdbc.update("""
                        update integration_links set state = 'CONNECTED', paused_at = null
                        where id = ? and user_id = ? and state = 'PAUSED'""", linkId, user.getId());
        if (changed == 0) {
            get(user, linkId); // not found, if it is not theirs
            throw new ApiException(HttpStatus.CONFLICT, paused
                    ? "Only a connected link can be paused." : "This link is not paused.");
        }
        if (!paused) {
            refreshState(linkId);
        }
        audit.logSuccess(user.getUsername(), paused ? "INTEGRATION_LINK_PAUSED" : "INTEGRATION_LINK_RESUMED",
                "Link " + linkId, ip);
        events.publishEvent(new IntegrationChanged(user.getUsername(), paused ? "PAUSED" : "RESUMED"));
        return get(user, linkId);
    }

    /** Ends the link here at once, then tells the other side. If that fails the link is still ended. */
    public void disconnect(User user, UUID linkId, String ip) {
        requireOn();
        Link link = get(user, linkId);
        if ("DISCONNECTED".equals(link.state())) {
            return;
        }
        boolean connected = end(linkId);
        audit.logSuccess(user.getUsername(), "INTEGRATION_LINK_ENDED", "Link " + linkId, ip);
        events.publishEvent(new IntegrationChanged(user.getUsername(), "DISCONNECTED"));
        if (connected && properties.configured()) {
            PeerClient.Reply reply = peer.call("POST", "/api/v1/service/links/" + linkId + "/disconnect", null, null,
                    UUID.randomUUID().toString());
            if (!reply.ok()) {
                log.warn("The other side was not told of a disconnect: linkId={} status={}", linkId, reply.status());
            }
        }
    }

    /** Money in and out over time, as the Cashflow Platform holds it: what that side really has. */
    public String series(User user, UUID linkId, LocalDate from, LocalDate to, String bucket) {
        requireConfigured();
        Link link = get(user, linkId);
        if ("PENDING".equals(link.state()) || "DISCONNECTED".equals(link.state())) {
            throw new ApiException(HttpStatus.CONFLICT, "This link is not connected.");
        }
        String size = bucket == null || bucket.isBlank() ? "DAY" : bucket.toUpperCase(Locale.ROOT);
        if (!Set.of("DAY", "WEEK", "MONTH").contains(size)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "bucket: must be DAY, WEEK or MONTH");
        }
        // Rebuilt from what was parsed, so that nothing the caller typed is passed on as it was
        String query = (from == null ? "" : "from=" + from + "&") + (to == null ? "" : "to=" + to + "&")
                + "bucket=" + size;
        PeerClient.Reply reply = peer.call("GET", "/api/v1/service/links/" + linkId + "/series", query, null,
                UUID.randomUUID().toString());
        if (!reply.ok()) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "The Cashflow Platform did not answer.");
        }
        return reply.body();
    }

    // ---- The other service's calls ------------------------------------------------------------

    /** A wrong, used or expired code all give the same empty answer. */
    public Optional<Link> redeem(String rawCode, long businessId) {
        String code = rawCode == null ? "" : rawCode.trim().replace("-", "").toUpperCase(Locale.ROOT);
        if (!CODE.matcher(code).matches()) {
            return Optional.empty();
        }
        // One statement, so a code can be used by one caller only
        List<Object[]> used = jdbc.query("""
                        update integration_links
                        set state = 'CONNECTED', code_hash = null, code_expires_at = null,
                            cashflow_business_id = ?, connected_at = now(), problem = null
                        where code_hash = ? and state = 'PENDING' and code_expires_at > now()
                        returning id, user_id""",
                (row, n) -> new Object[]{row.getObject("id", UUID.class), row.getLong("user_id")},
                businessId, hash(code));
        if (used.isEmpty()) {
            return Optional.empty();
        }
        UUID id = (UUID) used.get(0)[0];
        String username = usernameOf((Long) used.get(0)[1]);
        audit.logSuccess(username, "INTEGRATION_LINK_CONNECTED", "Link " + id, "service");
        events.publishEvent(new IntegrationChanged(username, "CONNECTED"));
        return jdbc.query(SELECT_LINK + "where l.id = ?", (row, n) -> link(row), id).stream().findFirst();
    }

    /** The other side ended it. Repeating this changes nothing. */
    public void disconnectedByPeer(UUID linkId) {
        List<Long> owner = jdbc.queryForList("select user_id from integration_links where id = ?", Long.class, linkId);
        if (owner.isEmpty()) {
            throw notFound();
        }
        if (end(linkId)) {
            String username = usernameOf(owner.get(0));
            audit.logSuccess(username, "INTEGRATION_LINK_ENDED", "Link " + linkId + " ended by the other side", "service");
            events.publishEvent(new IntegrationChanged(username, "DISCONNECTED"));
        }
    }

    // ---- Used by the sending and comparing jobs -----------------------------------------------

    /** Back to CONNECTED once nothing has failed and the last comparison agreed. */
    public void refreshState(UUID linkId) {
        jdbc.update("""
                update integration_links l set state = 'CONNECTED', problem = null
                where l.id = ? and l.state = 'ERROR'
                  and not exists (select 1 from integration_outbox o where o.link_id = l.id and o.status = 'DEAD')
                  and not exists (select 1 from (select ok, their_count from integration_reconciliation r
                                                 where r.link_id = l.id order by checked_at desc, id desc limit 1) last
                                  where last.ok = false and last.their_count is not null)""", linkId);
    }

    public void markError(UUID linkId, String problem) {
        jdbc.update("""
                update integration_links set state = 'ERROR', problem = ?
                where id = ? and state in ('CONNECTED', 'ERROR')""", problem, linkId);
    }

    public void tell(UUID linkId, String status) {
        jdbc.query("select u.username from integration_links l join users u on u.id = l.user_id where l.id = ?",
                (row, n) -> row.getString(1), linkId).forEach(username ->
                events.publishEvent(new IntegrationChanged(username, status)));
    }

    // ---- Helpers --------------------------------------------------------------------------------

    private static final String SELECT_LINK = """
            select l.id, l.state, l.scopes, l.connected_at, l.last_sync_at, l.problem,
                   (select count(*) from integration_outbox o where o.link_id = l.id and o.status = 'DELIVERED') delivered,
                   (select count(*) from integration_outbox o where o.link_id = l.id and o.status = 'PENDING') retrying,
                   (select count(*) from integration_outbox o where o.link_id = l.id and o.status = 'DEAD') failed
            from integration_links l\s""";

    private static Link link(ResultSet row) throws SQLException {
        long retrying = row.getLong("retrying");
        String state = row.getString("state");
        // Events waiting or on their way make a healthy link look busy; the other states say more
        if ("CONNECTED".equals(state) && retrying > 0) {
            state = "SYNCING";
        }
        return new Link(row.getObject("id", UUID.class), state, Arrays.asList(row.getString("scopes").split(",")),
                instant(row, "connected_at"), instant(row, "last_sync_at"),
                new Counts(row.getLong("delivered"), retrying, row.getLong("failed")), row.getString("problem"));
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        var stamp = row.getTimestamp(column);
        return stamp == null ? null : stamp.toInstant();
    }

    /** Ends a link and drops what was waiting for it, in one step. True if it was connected before. */
    private boolean end(UUID linkId) {
        return Boolean.TRUE.equals(inTransaction.execute(status -> {
            List<Boolean> wasConnected = jdbc.query("""
                            update integration_links set state = 'DISCONNECTED', code_hash = null,
                                code_expires_at = null, problem = null
                            where id = ? and state <> 'DISCONNECTED'
                            returning connected_at is not null""",
                    (row, n) -> row.getBoolean(1), linkId);
            jdbc.update("""
                    update integration_outbox set status = 'DROPPED', last_error = 'The link was disconnected.'
                    where link_id = ? and status = 'PENDING'""", linkId);
            return !wasConnected.isEmpty() && wasConnected.get(0);
        }));
    }

    private boolean hasOpenLink(long userId) {
        return !jdbc.queryForList("""
                select 1 from integration_links where user_id = ?
                  and (state in ('CONNECTED', 'PAUSED', 'ERROR')
                       or (state = 'PENDING' and code_expires_at > now()))""", userId).isEmpty();
    }

    private String usernameOf(long userId) {
        return jdbc.queryForObject("select username from users where id = ?", String.class, userId);
    }

    private static String checkedScopes(ConsentRequest consent) {
        if (consent == null || consent.scopes() == null || consent.scopes().isEmpty()
                || !SCOPES.containsAll(consent.scopes()) || !consent.scopes().contains("TRANSACTIONS")) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "scopes: must include TRANSACTIONS, and may include BALANCE");
        }
        return consent.scopes().stream().distinct().sorted().collect(java.util.stream.Collectors.joining(","));
    }

    private static String newCode() {
        StringBuilder code = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            code.append(CODE_ALPHABET[RANDOM.nextInt(CODE_ALPHABET.length)]);
        }
        return code.toString();
    }

    static String hash(String code) {
        return LedgerRow.sha256("integration-link-code|" + code);
    }

    static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "Not found.");
    }
}
