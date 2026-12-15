package com.global.atm_blockchain.realtime;

import com.global.atm_blockchain.integration.IntegrationChanged;
import com.global.atm_blockchain.notice.Notices;
import com.global.atm_blockchain.payment.LedgerChanged;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Map;

/** Tells connected clients what changed. Nothing is made up. */
@Component
public class LiveUpdates {

    private final SimpMessagingTemplate messaging;

    public LiveUpdates(SimpMessagingTemplate messaging) {
        this.messaging = messaging;
    }

    /** After the commit, so that a client that refetches sees the change. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void ledgerChanged(LedgerChanged change) {
        messaging.convertAndSendToUser(change.username(), WebSocketConfig.USER_EVENTS,
                Map.of("type", change.type(), "status", change.status()));
    }

    /** Also when there is no commit to wait for, as when the scheduler writes a notice. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void noticeAdded(Notices.Added added) {
        messaging.convertAndSendToUser(added.username(), WebSocketConfig.USER_EVENTS,
                Map.of("type", "NOTICE", "status", "NEW"));
    }

    /** A link changed or an event moved on: the screen asks the API what it now shows. No amounts here. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void integrationChanged(IntegrationChanged change) {
        messaging.convertAndSendToUser(change.username(), WebSocketConfig.USER_EVENTS,
                Map.of("type", "INTEGRATION", "status", change.status()));
    }
}
