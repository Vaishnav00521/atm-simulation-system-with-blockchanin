package com.global.atm_blockchain.integration;

import com.global.atm_blockchain.realtime.LiveUpdates;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class IntegrationLiveMessageTest {

    @Test
    void aChangeIsAnnouncedToThatPersonOnlyAndCarriesNoAmount() {
        SimpMessagingTemplate messaging = mock(SimpMessagingTemplate.class);
        new LiveUpdates(messaging).integrationChanged(new IntegrationChanged("asha", "DELIVERED"));
        verify(messaging).convertAndSendToUser("asha", "/queue/events",
                Map.of("type", "INTEGRATION", "status", "DELIVERED"));
    }
}
