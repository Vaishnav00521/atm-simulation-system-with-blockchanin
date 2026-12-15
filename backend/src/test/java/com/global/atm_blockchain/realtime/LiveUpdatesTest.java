package com.global.atm_blockchain.realtime;

import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.auth.SessionService;
import com.global.atm_blockchain.payment.PaymentType;
import com.global.atm_blockchain.support.Bearer;
import com.global.atm_blockchain.support.LedgerTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** The live-update socket on a running server. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class LiveUpdatesTest extends LedgerTestSupport {

    private static final String LOCALHOST = "127.0.0.1";

    @LocalServerPort private int port;
    @Autowired private SessionService sessions;

    private static final class Listener extends StompSessionHandlerAdapter implements StompFrameHandler {
        final BlockingQueue<Map<?, ?>> received = new LinkedBlockingQueue<>();
        final BlockingQueue<String> errors = new LinkedBlockingQueue<>();

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return Map.class;
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            if (headers.getDestination() == null) {
                errors.add(String.valueOf(headers.getFirst("message")));
            } else {
                received.add((Map<?, ?>) payload);
            }
        }

        @Override
        public void handleTransportError(StompSession session, Throwable exception) {
            errors.add(exception.toString());
        }
    }

    @Test
    void bothSidesOfATransferAreToldWhenItHasHappened() throws Exception {
        User sender = newUser("50");
        User recipient = newUser("0");
        Listener senderListener = new Listener();
        Listener recipientListener = new Listener();
        StompSession senderSession = connect(sender, senderListener);
        StompSession recipientSession = connect(recipient, recipientListener);
        senderSession.subscribe("/user/queue/events", senderListener);
        recipientSession.subscribe("/user/queue/events", recipientListener);
        Thread.sleep(300); // the broker registers subscriptions asynchronously

        pay(sender, PaymentType.TRANSFER, "5", recipient.getUsername(), newKey());

        Map<?, ?> sent = senderListener.received.poll(5, TimeUnit.SECONDS);
        Map<?, ?> arrived = recipientListener.received.poll(5, TimeUnit.SECONDS);
        assertEquals(Map.of("type", "TRANSFER", "status", "SUCCESS"), sent);
        assertEquals(Map.of("type", "TRANSFER", "status", "SUCCESS"), arrived);
        assertNull(senderListener.received.poll(500, TimeUnit.MILLISECONDS), "only one's own events");

        senderSession.disconnect();
        recipientSession.disconnect();
    }

    @Test
    void aConnectionNeedsALiveSession() {
        assertThrows(ExecutionException.class, () -> connect((String) null, new Listener(), null));
        assertThrows(ExecutionException.class, () -> connect("Bearer nonsense", new Listener(), null));

        User user = newUser("1");
        String bearer = Bearer.of(sessions, user, LOCALHOST);
        sessions.revokeAll(user.getId());
        assertThrows(ExecutionException.class, () -> connect(bearer, new Listener(), null));
    }

    @Test
    void anotherSiteCannotOpenTheSocket() {
        User user = newUser("1");

        assertThrows(ExecutionException.class,
                () -> connect(Bearer.of(sessions, user, LOCALHOST), new Listener(), "https://evil.example"));
    }

    @Test
    void onlyOwnEventsMayBeHeardAndNothingSent() throws Exception {
        User user = newUser("1");
        for (String destination : new String[]{"/queue/events", "/topic/prices", "/queue/events-userabc"}) {
            Listener listener = new Listener();
            StompSession session = connect(user, listener);
            session.subscribe(destination, listener);
            assertNotNull(listener.errors.poll(5, TimeUnit.SECONDS), destination);
        }

        Listener listener = new Listener();
        StompSession session = connect(user, listener);
        session.send("/topic/prices", Map.of("usd", 1));
        assertNotNull(listener.errors.poll(5, TimeUnit.SECONDS), "a send");
    }

    private StompSession connect(User user, Listener listener) throws Exception {
        return connect(Bearer.of(sessions, user, LOCALHOST), listener, null);
    }

    private StompSession connect(String authorization, Listener listener, String origin) throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new MappingJackson2MessageConverter());
        WebSocketHttpHeaders handshake = new WebSocketHttpHeaders();
        if (origin != null) {
            handshake.setOrigin(origin);
        }
        StompHeaders headers = new StompHeaders();
        if (authorization != null) {
            headers.add("Authorization", authorization);
        }
        return client.connectAsync("ws://" + LOCALHOST + ":" + port + "/ws", handshake, headers, listener)
                .get(5, TimeUnit.SECONDS);
    }
}
