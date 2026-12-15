package com.global.atm_blockchain.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.global.atm_blockchain.audit.AuditLogService;
import com.global.atm_blockchain.config.properties.IntegrationProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Sends the events waiting in the outbox to the Cashflow Platform. A batch is claimed with
 * FOR UPDATE SKIP LOCKED and given a lease, so that two instances never send the same row at once
 * and a crash in the middle leaves the row to be tried again once the lease runs out. The receiver
 * ignores an event it has already stored, so trying twice does no harm.
 *
 * <p>Logs carry ids, kind, attempt and a short reason. Never an amount, a name, a code or a signature.
 */
@Component
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);
    private static final int BATCH = 20;
    /** Longer than a request may take, so that a row in flight is not claimed by someone else. */
    private static final int LEASE_SECONDS = 60;

    private record Claimed(UUID eventId, UUID linkId, long sequence, String kind, BigDecimal amount, String currency,
                           BigDecimal balanceAfter, Instant occurredAt, String traceId, int attempts) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate inTransaction;
    private final IntegrationProperties properties;
    private final PeerClient peer;
    private final IntegrationLinks links;
    private final AuditLogService audit;
    private final ObjectMapper json;

    public OutboxDispatcher(DataSource dataSource, PlatformTransactionManager transactionManager,
                            IntegrationProperties properties, PeerClient peer, IntegrationLinks links,
                            AuditLogService audit, ObjectMapper json) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.inTransaction = new TransactionTemplate(transactionManager);
        this.properties = properties;
        this.peer = peer;
        this.links = links;
        this.audit = audit;
        this.json = json;
    }

    @Scheduled(fixedDelayString = "PT2S", initialDelayString = "PT15S")
    public void run() {
        try {
            runOnce();
        } catch (RuntimeException e) {
            // One bad pass must not stop the schedule
            log.error("Sending events failed: {}", e.getClass().getSimpleName());
        }
    }

    /** One pass. Returns how many events it tried. */
    public int runOnce() {
        if (!properties.configured()) {
            return 0;
        }
        List<Claimed> batch = claim();
        for (Claimed event : batch) {
            MDC.put("requestId", event.traceId() == null ? event.eventId().toString() : event.traceId());
            try {
                send(event);
            } finally {
                MDC.remove("requestId");
            }
        }
        return batch.size();
    }

    private List<Claimed> claim() {
        return inTransaction.execute(status -> {
            // A paused link is left alone; its events stay queued until it is resumed
            List<Claimed> due = jdbc.query("""
                            select o.event_id, o.link_id, o.sequence, o.kind, o.amount, o.currency, o.balance_after,
                                   o.occurred_at, o.trace_id, o.attempts
                            from integration_outbox o join integration_links l on l.id = o.link_id
                            where o.status = 'PENDING' and o.next_attempt_at <= now() and l.state in ('CONNECTED', 'ERROR')
                            order by o.link_id, o.sequence
                            limit ? for update of o skip locked""",
                    (row, n) -> new Claimed(row.getObject("event_id", UUID.class), row.getObject("link_id", UUID.class),
                            row.getLong("sequence"), row.getString("kind"), row.getBigDecimal("amount"),
                            row.getString("currency"), row.getBigDecimal("balance_after"),
                            row.getTimestamp("occurred_at").toInstant(), row.getString("trace_id"),
                            row.getInt("attempts") + 1),
                    BATCH);
            for (Claimed event : due) {
                jdbc.update("""
                        update integration_outbox set attempts = ?, next_attempt_at = now() + make_interval(secs => ?)
                        where event_id = ?""", event.attempts(), (double) LEASE_SECONDS, event.eventId());
            }
            return due;
        });
    }

    private void send(Claimed event) {
        PeerClient.Reply reply = peer.call("POST", "/api/v1/service/events", null, envelope(event),
                event.traceId());
        if (reply.ok()) {
            delivered(event);
            return;
        }
        String reason = reasonFor(reply);
        if (!RetryPolicy.worthRetrying(reply.status())) {
            dead(event, reason);
        } else if (event.attempts() >= properties.maxAttempts()) {
            dead(event, "Gave up after " + event.attempts() + " tries. " + reason);
        } else {
            Duration wait = RetryPolicy.wait(event.attempts(), ThreadLocalRandom.current().nextDouble(),
                    reply.retryAfter());
            jdbc.update("""
                    update integration_outbox set next_attempt_at = now() + make_interval(secs => ?), last_error = ?
                    where event_id = ?""", (double) wait.toSeconds(), reason, event.eventId());
            log.info("Event will be tried again: eventId={} linkId={} kind={} attempt={} waitSeconds={} reason={}",
                    event.eventId(), event.linkId(), event.kind(), event.attempts(), wait.toSeconds(), reason);
            links.tell(event.linkId(), "RETRYING");
        }
    }

    private void delivered(Claimed event) {
        jdbc.update("""
                update integration_outbox set status = 'DELIVERED', delivered_at = now(), last_error = null
                where event_id = ?""", event.eventId());
        jdbc.update("update integration_links set last_sync_at = now() where id = ?", event.linkId());
        links.refreshState(event.linkId());
        log.info("Event delivered: eventId={} linkId={} kind={} attempt={}", event.eventId(), event.linkId(),
                event.kind(), event.attempts());
        links.tell(event.linkId(), "DELIVERED");
    }

    private void dead(Claimed event, String reason) {
        inTransaction.executeWithoutResult(status -> {
            jdbc.update("""
                    update integration_outbox set status = 'DEAD', last_error = ? where event_id = ?""",
                    reason, event.eventId());
            jdbc.update("insert into integration_dead_letter (event_id, reason, attempts) values (?, ?, ?)",
                    event.eventId(), reason, event.attempts());
        });
        links.markError(event.linkId(), "An event could not be delivered. Open the history and choose Retry.");
        log.warn("Event failed for good: eventId={} linkId={} kind={} attempt={} reason={}", event.eventId(),
                event.linkId(), event.kind(), event.attempts(), reason);
        List<String> owner = jdbc.queryForList("""
                select u.username from integration_links l join users u on u.id = l.user_id where l.id = ?""",
                String.class, event.linkId());
        owner.forEach(username -> audit.logFailure(username, "INTEGRATION_EVENT_FAILED",
                "Event " + event.eventId() + " (" + event.kind() + ") failed after " + event.attempts() + " tries",
                "system"));
        links.tell(event.linkId(), "FAILED");
    }

    /** The event as the receiver gets it. The amount is a string with two decimals, never a float. */
    private String envelope(Claimed event) {
        ObjectNode data = json.createObjectNode()
                .put("kind", event.kind())
                .put("amount", event.amount().setScale(2).toPlainString())
                .put("currency", event.currency());
        if (event.balanceAfter() != null) {
            data.put("balanceAfter", event.balanceAfter().setScale(2).toPlainString());
        }
        ObjectNode body = json.createObjectNode()
                .put("eventId", event.eventId().toString())
                .put("linkId", event.linkId().toString())
                .put("type", "transaction.completed")
                .put("occurredAt", event.occurredAt().toString())
                .put("sequence", event.sequence());
        body.set("data", data);
        return body.toString();
    }

    /** In words, with nothing from the event in it. */
    private static String reasonFor(PeerClient.Reply reply) {
        if (reply.status() == 0) {
            return reply.failure();
        }
        return switch (reply.status()) {
            case 401, 403 -> "The Cashflow Platform did not accept the signature (HTTP " + reply.status()
                    + "). Check that both sides have the same secrets and a correct clock.";
            case 404 -> "The Cashflow Platform does not know this link (HTTP 404).";
            case 400, 422 -> "The Cashflow Platform refused the event as invalid (HTTP " + reply.status() + ").";
            case 429 -> "The Cashflow Platform asked us to slow down (HTTP 429).";
            default -> reply.status() >= 500
                    ? "The Cashflow Platform had a problem (HTTP " + reply.status() + ")."
                    : "The Cashflow Platform refused the event (HTTP " + reply.status() + ").";
        };
    }

    /** Only used by tests, to put a lease in the past without waiting for it. */
    void expireLeases() {
        jdbc.update("update integration_outbox set next_attempt_at = now() where status = 'PENDING'");
    }
}
