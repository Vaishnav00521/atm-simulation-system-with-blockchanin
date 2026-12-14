package com.global.atm_blockchain.realtime;

import com.global.atm_blockchain.auth.SessionService;
import com.global.atm_blockchain.common.ClientIpResolver;
import com.global.atm_blockchain.config.properties.AppProperties;
import com.global.atm_blockchain.util.JwtUtil;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.security.Principal;
import java.util.Map;
import java.util.Set;

/**
 * Live updates over STOMP at /ws, on the same port as the API. A connection is signed in
 * with the access token, may listen to its own events and may send nothing.
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    public static final String ENDPOINT = "/ws";
    public static final String USER_EVENTS = "/queue/events";

    private static final Set<String> SUBSCRIBABLE = Set.of("/user" + USER_EVENTS);
    private static final String ADDRESS = "clientAddress";

    private final JwtUtil jwtUtil;
    private final SessionService sessions;
    private final ClientIpResolver clientIpResolver;
    private final String[] allowedOrigins;
    private final boolean behindRewrite;
    // Enough for many open tabs
    private final ConnectionLimit connections = new ConnectionLimit(10);

    public WebSocketConfig(JwtUtil jwtUtil, SessionService sessions, ClientIpResolver clientIpResolver,
                           AppProperties properties) {
        this.jwtUtil = jwtUtil;
        this.sessions = sessions;
        this.clientIpResolver = clientIpResolver;
        this.allowedOrigins = properties.cors().allowedOrigins().toArray(String[]::new);
        this.behindRewrite = !properties.network().proxySecret().isBlank();
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint(ENDPOINT)
                .setAllowedOrigins(allowedOrigins)
                .addInterceptors(rememberAddress());
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        ThreadPoolTaskScheduler heartbeats = new ThreadPoolTaskScheduler();
        heartbeats.setThreadNamePrefix("ws-heartbeat-");
        heartbeats.setDaemon(true);
        heartbeats.initialize();
        // Heartbeats keep proxies from closing quiet connections
        registry.enableSimpleBroker("/queue")
                .setHeartbeatValue(new long[]{25_000, 25_000})
                .setTaskScheduler(heartbeats);
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registry) {
        registry.setMessageSizeLimit(8 * 1024); // clients send only CONNECT and SUBSCRIBE
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor frame = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
                if (frame == null || frame.getCommand() == null) {
                    return message; // a heartbeat
                }
                switch (frame.getCommand()) {
                    case CONNECT, STOMP -> {
                        Principal user = signIn(frame);
                        if (!connections.open(frame.getSessionId(), user.getName())) {
                            throw new MessagingException("Too many open connections");
                        }
                        frame.setUser(user);
                    }
                    case SUBSCRIBE -> {
                        if (frame.getUser() == null || !SUBSCRIBABLE.contains(frame.getDestination())) {
                            throw new MessagingException("Subscription refused");
                        }
                    }
                    case SEND -> throw new MessagingException("This server takes no messages");
                    default -> {
                    }
                }
                return message;
            }
        });
    }

    @EventListener
    public void closed(SessionDisconnectEvent event) {
        connections.close(event.getSessionId());
    }

    /* The same test as for an HTTP request: a valid token of a session that is still open. */
    private Principal signIn(StompHeaderAccessor frame) {
        String header = frame.getFirstNativeHeader("Authorization");
        Map<String, Object> attributes = frame.getSessionAttributes();
        String address = attributes == null ? null : (String) attributes.get(ADDRESS);
        if (header != null && header.startsWith("Bearer ") && address != null) {
            try {
                JwtUtil.AccessClaims claims = jwtUtil.parse(header.substring(7));
                // Behind the web host's rewrite this socket takes another path than the sign-in did,
                // so its address need not match. It can only listen to the user's own events
                var session = behindRewrite ? sessions.findOpen(claims) : sessions.findUsable(claims, address);
                if (session.isPresent()) {
                    String username = claims.username();
                    return () -> username;
                }
            } catch (RuntimeException e) {
                throw new MessagingException("Please log in.");
            }
        }
        throw new MessagingException("Please log in.");
    }

    private HandshakeInterceptor rememberAddress() {
        return new HandshakeInterceptor() {
            @Override
            public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                           WebSocketHandler handler, Map<String, Object> attributes) {
                if (request instanceof ServletServerHttpRequest servlet) {
                    attributes.put(ADDRESS, clientIpResolver.resolve(servlet.getServletRequest()));
                }
                return true;
            }

            @Override
            public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                       WebSocketHandler handler, Exception exception) {
            }
        };
    }
}
