package com.global.atm_blockchain.fraud;

import com.global.atm_blockchain.config.properties.FraudProperties;
import com.global.atm_blockchain.payment.Transaction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Flags what a person should look at. Nothing is blocked here: the limits and approvals do
 * that. An alert is written once and can only be marked as seen.
 */
@Service
public class FraudAlerts {

    public enum Kind { LARGE_AMOUNT, NEW_DEVICE, REPEATED_FAILURES }

    public record Alert(long id, String username, String kind, String detail, String reference,
                        Instant createdAt, Instant acknowledgedAt) {}

    private static final Logger log = LoggerFactory.getLogger(FraudAlerts.class);
    private static final int DETAIL_LENGTH = 255;

    private static final String SELECT = """
            select f.id, u.username, f.kind, f.detail, t.reference_id, f.created_at, f.acknowledged_at
            from fraud_alerts f join users u on u.id = f.user_id
            left join transactions t on t.id = f.transaction_id
            """;

    private static final RowMapper<Alert> ALERT = (row, n) -> {
        OffsetDateTime seen = row.getObject("acknowledged_at", OffsetDateTime.class);
        return new Alert(row.getLong("id"), row.getString("username"), row.getString("kind"),
                row.getString("detail"), row.getString("reference_id"),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                seen == null ? null : seen.toInstant());
    };

    private final JdbcTemplate jdbc;
    private final TransactionTemplate inTransaction;
    private final FraudProperties properties;

    public FraudAlerts(DataSource dataSource, PlatformTransactionManager transactionManager,
                       FraudProperties properties) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.inTransaction = new TransactionTemplate(transactionManager);
        this.properties = properties;
    }

    /** Call inside the payment's transaction, so that there is no alert for a payment that never was. */
    public void outgoingPayment(long userId, Transaction payment) {
        if (payment.getAmount().compareTo(properties.largeAmount()) >= 0) {
            raise(userId, Kind.LARGE_AMOUNT, payment.getType() + " of " + payment.getCurrency() + " "
                    + payment.getAmount().toPlainString(), payment.getId());
        }
    }

    public void newDevice(long userId, String device) {
        raise(userId, Kind.NEW_DEVICE, "Sign-in from a new device: " + device, null);
    }

    /** Call after a refused attempt has been written to the audit log. */
    public void refusedAttempt(String username) {
        inTransaction.executeWithoutResult(status -> {
            List<Long> found = jdbc.queryForList("select id from users where username = ?", Long.class, username);
            if (found.isEmpty()) {
                return;
            }
            long userId = found.getFirst();
            // One at a time per person, so that a burst of failures raises one alert
            jdbc.query("select pg_advisory_xact_lock(hashtext('repeated-failures'), ?)",
                    row -> null, Math.toIntExact(userId % Integer.MAX_VALUE));
            Integer failures = jdbc.queryForObject("""
                            select count(*) from audit_log
                            where username = ? and outcome = 'FAILURE' and action like '%FAILED' and created_at > ?""",
                    Integer.class, username, LocalDateTime.now().minus(properties.failureWindow()));
            if (failures < properties.repeatedFailures()) {
                return;
            }
            Boolean told = jdbc.queryForObject("""
                            select exists (select 1 from fraud_alerts where user_id = ? and kind = ?
                                           and created_at > now() - make_interval(secs => ?))""",
                    Boolean.class, userId, Kind.REPEATED_FAILURES.name(),
                    (double) properties.failureWindow().toSeconds());
            if (!told) {
                raise(userId, Kind.REPEATED_FAILURES, failures + " refused attempts in "
                        + properties.failureWindow().toMinutes() + " minutes", null);
            }
        });
    }

    public List<Alert> of(String username, int page, int size) {
        return jdbc.query(SELECT + "where u.username = ? order by f.id desc limit ? offset ?",
                ALERT, username, size, (long) page * size);
    }

    public List<Alert> all(int page, int size) {
        return jdbc.query(SELECT + "order by f.id desc limit ? offset ?", ALERT, size, (long) page * size);
    }

    public long unseen(String username) {
        return jdbc.queryForObject("""
                select count(*) from fraud_alerts f join users u on u.id = f.user_id
                where u.username = ? and f.acknowledged_at is null""", Long.class, username);
    }

    /** False if this person has no such alert. */
    public boolean acknowledge(String username, long id) {
        return jdbc.update("""
                update fraud_alerts set acknowledged_at = coalesce(acknowledged_at, now())
                where id = ? and user_id = (select id from users where username = ?)""", id, username) == 1;
    }

    private void raise(long userId, Kind kind, String detail, Long transactionId) {
        String shortened = detail.length() <= DETAIL_LENGTH ? detail : detail.substring(0, DETAIL_LENGTH);
        jdbc.update("insert into fraud_alerts (user_id, kind, detail, transaction_id) values (?, ?, ?, ?)",
                userId, kind.name(), shortened, transactionId);
        log.warn("Fraud alert {} for user {}", kind, userId);
    }
}
