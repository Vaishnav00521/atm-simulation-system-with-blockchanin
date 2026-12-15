package com.global.atm_blockchain.integration;

import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.audit.AuditLogService;
import com.global.atm_blockchain.common.ApiException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The history of what was sent for a person, and trying a failed event again. */
@Service
public class IntegrationEvents {

    public record EventView(UUID eventId, UUID linkId, String kind, String amount, String currency, Instant occurredAt,
                            String status, int attempts, int maxAttempts, Instant nextAttemptAt, Instant deliveredAt,
                            String lastError) {}

    public record EventPage(List<EventView> events, int page, int size, long totalElements) {}

    /** What a person sees, mapped to what the outbox stores. */
    private static final Map<String, String> STATUS = Map.of("DELIVERED", "DELIVERED", "RETRYING", "PENDING",
            "FAILED", "DEAD");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate inTransaction;
    private final IntegrationLinks links;
    private final com.global.atm_blockchain.config.properties.IntegrationProperties properties;
    private final AuditLogService audit;
    private final ApplicationEventPublisher events;

    public IntegrationEvents(DataSource dataSource, PlatformTransactionManager transactionManager,
                             IntegrationLinks links,
                             com.global.atm_blockchain.config.properties.IntegrationProperties properties,
                             AuditLogService audit, ApplicationEventPublisher events) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.inTransaction = new TransactionTemplate(transactionManager);
        this.links = links;
        this.properties = properties;
        this.audit = audit;
        this.events = events;
    }

    /** Newest first. Only the person's own links; a link that is not theirs gives an empty page, not an error. */
    public EventPage history(User user, UUID linkId, String status, int page, int size) {
        links.requireOn();
        int limit = Math.min(Math.max(size, 1), 100);
        int offset = Math.max(page, 0) * limit;
        String stored = null;
        if (status != null && !status.isBlank()) {
            stored = STATUS.get(status);
            if (stored == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "status: must be DELIVERED, RETRYING or FAILED");
            }
        }
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(
                "where l.user_id = ? and o.status in ('PENDING', 'DELIVERED', 'DEAD')");
        args.add(user.getId());
        if (linkId != null) {
            where.append(" and o.link_id = ?");
            args.add(linkId);
        }
        if (stored != null) {
            where.append(" and o.status = ?");
            args.add(stored);
        }
        long total = jdbc.queryForObject("select count(*) from integration_outbox o join integration_links l "
                + "on l.id = o.link_id " + where, Long.class, args.toArray());
        args.add(limit);
        args.add(offset);
        List<EventView> found = jdbc.query(SELECT + where + " order by o.created_at desc, o.sequence desc limit ? offset ?",
                (row, n) -> view(row), args.toArray());
        return new EventPage(found, Math.max(page, 0), limit, total);
    }

    /** Only a failed event can be tried again; it goes back to the queue with its tries counted afresh. */
    public EventView retry(User user, UUID eventId, String ip) {
        links.requireOn();
        // Locked, so that two taps on Retry queue it once
        UUID linkId = inTransaction.execute(status -> {
            List<String[]> found = jdbc.query("""
                            select o.status, l.state, o.link_id::text from integration_outbox o
                            join integration_links l on l.id = o.link_id
                            where o.event_id = ? and l.user_id = ? for update of o""",
                    (row, n) -> new String[]{row.getString(1), row.getString(2), row.getString(3)},
                    eventId, user.getId());
            if (found.isEmpty()) {
                throw IntegrationLinks.notFound();
            }
            if (!"DEAD".equals(found.get(0)[0])) {
                throw new ApiException(HttpStatus.CONFLICT, "Only a failed event can be tried again.");
            }
            if ("DISCONNECTED".equals(found.get(0)[1])) {
                throw new ApiException(HttpStatus.CONFLICT, "This link is disconnected.");
            }
            jdbc.update("""
                    update integration_outbox set status = 'PENDING', attempts = 0, next_attempt_at = now(),
                        last_error = null where event_id = ? and status = 'DEAD'""", eventId);
            jdbc.update("update integration_dead_letter set retried_at = now() where event_id = ? and retried_at is null",
                    eventId);
            return UUID.fromString(found.get(0)[2]);
        });
        links.refreshState(linkId);
        audit.logSuccess(user.getUsername(), "INTEGRATION_EVENT_RETRY", "Event " + eventId, ip);
        events.publishEvent(new IntegrationChanged(user.getUsername(), "RETRYING"));
        return jdbc.query(SELECT + "where o.event_id = ?", (row, n) -> view(row), eventId).get(0);
    }

    private static final String SELECT = """
            select o.event_id, o.link_id, o.kind, o.amount, o.currency, o.occurred_at, o.status, o.attempts,
                   o.next_attempt_at, o.delivered_at, o.last_error
            from integration_outbox o join integration_links l on l.id = o.link_id\s""";

    private EventView view(ResultSet row) throws SQLException {
        String stored = row.getString("status");
        String status = switch (stored) {
            case "DELIVERED" -> "DELIVERED";
            case "DEAD" -> "FAILED";
            default -> "RETRYING";
        };
        var next = row.getTimestamp("next_attempt_at");
        var delivered = row.getTimestamp("delivered_at");
        return new EventView(row.getObject("event_id", UUID.class), row.getObject("link_id", UUID.class),
                row.getString("kind"), row.getBigDecimal("amount").setScale(2).toPlainString(),
                row.getString("currency"), row.getTimestamp("occurred_at").toInstant(), status, row.getInt("attempts"),
                properties.maxAttempts(), "PENDING".equals(stored) && next != null ? next.toInstant() : null,
                delivered == null ? null : delivered.toInstant(), row.getString("last_error"));
    }
}
