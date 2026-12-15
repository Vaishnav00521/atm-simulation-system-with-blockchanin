package com.global.atm_blockchain.integration;

import com.global.atm_blockchain.config.properties.IntegrationProperties;
import com.global.atm_blockchain.common.RequestIdFilter;
import com.global.atm_blockchain.payment.PaymentCompleted;
import org.slf4j.MDC;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Turns a completed payment into events waiting to be sent, one for each linked person it touched.
 * It runs before the payment commits and uses the payment's own transaction, so that there is no
 * payment without its event and no event without its payment. A failure here undoes the payment.
 */
@Component
public class OutboxRecorder {

    private final JdbcTemplate jdbc;
    private final IntegrationProperties properties;
    private final ApplicationEventPublisher events;

    public OutboxRecorder(DataSource dataSource, IntegrationProperties properties, ApplicationEventPublisher events) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.properties = properties;
        this.events = events;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void record(PaymentCompleted payment) {
        // Switched off: nothing is queued. Links already made are kept and pick up again when it is on.
        if (!properties.enabled()) {
            return;
        }
        String trace = traceId();
        switch (payment.type()) {
            case DEPOSIT -> queue(payment, payment.payeeId(), payment.payeeUsername(), "DEPOSIT",
                    payment.payeeBalanceAfter(), trace);
            case WITHDRAW -> queue(payment, payment.payerId(), payment.payerUsername(), "WITHDRAWAL",
                    payment.payerBalanceAfter(), trace);
            case TRANSFER -> {
                queue(payment, payment.payerId(), payment.payerUsername(), "TRANSFER_OUT",
                        payment.payerBalanceAfter(), trace);
                queue(payment, payment.payeeId(), payment.payeeUsername(), "TRANSFER_IN",
                        payment.payeeBalanceAfter(), trace);
            }
            default -> { } // An opening balance is not a transaction anyone asked for
        }
    }

    private void queue(PaymentCompleted payment, Long userId, String username, String kind, BigDecimal balanceAfter,
                       String trace) {
        if (userId == null) {
            return;
        }
        // Taking the number also locks this person's link row, so numbers are given out once, in order.
        // Paused and failed links still record: nothing is lost while the person or the other side waits.
        List<Object[]> links = jdbc.query("""
                        update integration_links set next_sequence = next_sequence + 1
                        where user_id = ? and state in ('CONNECTED', 'PAUSED', 'ERROR')
                        returning id, scopes, next_sequence - 1 as sequence""",
                (row, n) -> new Object[]{row.getObject("id", UUID.class), row.getString("scopes"),
                        row.getLong("sequence")},
                userId);
        for (Object[] link : links) {
            boolean shareBalance = ((String) link[1]).contains("BALANCE");
            int added = jdbc.update("""
                            insert into integration_outbox (event_id, link_id, sequence, source_transaction_id, kind,
                                                            amount, currency, balance_after, occurred_at, trace_id)
                            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            on conflict (link_id, source_transaction_id, kind) do nothing""",
                    UUID.randomUUID(), link[0], link[2], payment.transactionId(), kind, payment.amount(),
                    payment.currency(), shareBalance ? balanceAfter : null,
                    java.sql.Timestamp.from(payment.occurredAt()), trace);
            if (added == 1) {
                events.publishEvent(new IntegrationChanged(username, "QUEUED"));
            }
        }
    }

    /** The payment's request ID, so that one search follows it through both services' logs. */
    static String traceId() {
        String requestId = MDC.get(RequestIdFilter.MDC_KEY);
        return requestId == null || requestId.length() > 64 ? UUID.randomUUID().toString() : requestId;
    }
}
