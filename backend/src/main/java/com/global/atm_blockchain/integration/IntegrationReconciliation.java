package com.global.atm_blockchain.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.global.atm_blockchain.audit.AuditLogService;
import com.global.atm_blockchain.config.properties.IntegrationProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Once a day, compares what the bank's own records say happened yesterday with what the Cashflow
 * Platform says it holds, for each active link. It reports and does not repair: a difference is
 * recorded, put in the audit log and shown on the link, and the usual remedy is Retry on a failed event.
 */
@Component
public class IntegrationReconciliation {

    /** A day is the person's day: India time, as the bank's other jobs use. */
    static final ZoneId BANK_DAY = ZoneId.of("Asia/Kolkata");

    private static final Logger log = LoggerFactory.getLogger(IntegrationReconciliation.class);

    public record Result(UUID linkId, LocalDate day, boolean ok, String note) {}

    private record Active(UUID id, long userId, String username, Instant connectedAt) {}

    private record Totals(int count, BigDecimal moneyIn, BigDecimal moneyOut) {}

    private final JdbcTemplate jdbc;
    private final IntegrationProperties properties;
    private final PeerClient peer;
    private final IntegrationLinks links;
    private final AuditLogService audit;
    private final ObjectMapper json;

    public IntegrationReconciliation(DataSource dataSource, IntegrationProperties properties, PeerClient peer,
                                     IntegrationLinks links, AuditLogService audit, ObjectMapper json) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.properties = properties;
        this.peer = peer;
        this.links = links;
        this.audit = audit;
        this.json = json;
    }

    @Scheduled(cron = "${app.integration.reconcile-cron:0 0 2 * * *}", zone = "Asia/Kolkata")
    public void daily() {
        try {
            reconcile(LocalDate.now(BANK_DAY).minusDays(1));
        } catch (RuntimeException e) {
            log.error("The daily comparison failed: {}", e.getClass().getSimpleName());
        }
    }

    public List<Result> reconcile(LocalDate day) {
        List<Result> results = new ArrayList<>();
        if (!properties.configured()) {
            return results;
        }
        // A paused link is not being sent to, so there is nothing fair to compare
        List<Active> active = jdbc.query("""
                        select l.id, l.user_id, u.username, l.connected_at from integration_links l
                        join users u on u.id = l.user_id
                        where l.state in ('CONNECTED', 'ERROR') and l.connected_at is not null""",
                (row, n) -> new Active(row.getObject("id", UUID.class), row.getLong("user_id"),
                        row.getString("username"), row.getTimestamp("connected_at").toInstant()));
        for (Active link : active) {
            results.add(check(link, day));
        }
        return results;
    }

    private Result check(Active link, LocalDate day) {
        Totals bank = bankTotals(link, day);
        PeerClient.Reply reply = peer.call("GET", "/api/v1/service/links/" + link.id() + "/summary",
                "date=" + day, null, UUID.randomUUID().toString());
        Totals theirs = reply.ok() ? parse(reply.body()) : null;
        boolean ok = theirs != null && bank.count() == theirs.count()
                && bank.moneyIn().compareTo(theirs.moneyIn()) == 0 && bank.moneyOut().compareTo(theirs.moneyOut()) == 0;
        String note = null;
        if (theirs == null) {
            note = "The Cashflow Platform did not give its totals for the day.";
        } else if (!ok) {
            int waiting = jdbc.queryForObject("""
                    select count(*) from integration_outbox where link_id = ? and status in ('PENDING', 'DEAD')
                      and occurred_at >= ? and occurred_at < ?""", Integer.class, link.id(),
                    Timestamp.from(start(day)), Timestamp.from(start(day.plusDays(1))));
            note = waiting > 0 ? waiting + " event(s) for the day have not been delivered."
                    : "The totals differ and nothing is waiting to be sent.";
        }
        jdbc.update("""
                        insert into integration_reconciliation (link_id, day, bank_count, bank_in, bank_out,
                                                                their_count, their_in, their_out, ok, note)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                link.id(), java.sql.Date.valueOf(day), bank.count(), bank.moneyIn(), bank.moneyOut(),
                theirs == null ? null : theirs.count(), theirs == null ? null : theirs.moneyIn(),
                theirs == null ? null : theirs.moneyOut(), ok, note);
        if (ok) {
            links.refreshState(link.id());
        } else {
            links.markError(link.id(), "The day " + day + " does not match the Cashflow Platform. " + note);
            audit.logFailure(link.username(), "INTEGRATION_MISMATCH", "Link " + link.id() + ", day " + day + ". " + note,
                    "system");
            log.warn("Daily comparison found a difference: linkId={} day={} note={}", link.id(), day, note);
        }
        links.tell(link.id(), ok ? "RECONCILED" : "MISMATCH");
        return new Result(link.id(), day, ok, note);
    }

    private Totals bankTotals(Active link, LocalDate day) {
        // Only what happened after the link began: nothing was promised for the time before
        Instant from = start(day).isAfter(link.connectedAt()) ? start(day) : link.connectedAt();
        return jdbc.queryForObject("""
                        select count(*),
                               coalesce(sum(case when payee_id = ? then amount else 0 end), 0),
                               coalesce(sum(case when payer_id = ? then amount else 0 end), 0)
                        from transactions
                        where (payer_id = ? or payee_id = ?) and type <> 'OPENING' and status = 'SUCCESS'
                          and created_at >= ? and created_at < ?""",
                (row, n) -> new Totals(row.getInt(1), row.getBigDecimal(2), row.getBigDecimal(3)),
                link.userId(), link.userId(), link.userId(), link.userId(), Timestamp.from(from),
                Timestamp.from(start(day.plusDays(1))));
    }

    private Totals parse(String body) {
        try {
            JsonNode node = json.readTree(body);
            return new Totals(node.path("count").asInt(), new BigDecimal(node.path("moneyIn").asText()),
                    new BigDecimal(node.path("moneyOut").asText()));
        } catch (Exception malformed) {
            return null;
        }
    }

    private static Instant start(LocalDate day) {
        return day.atStartOfDay(BANK_DAY).toInstant();
    }
}
