package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.config.properties.AttackGuardProperties;
import com.global.atm_blockchain.security.AuditLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Remembers which addresses are behaving like attackers and closes signing in to them for a
 * while, longer each time. Rate limits slow a guesser down; this stops one that carries on.
 *
 * <p>Only the ways of signing in are closed (see FloodLimitFilter), so that people already
 * signed in behind the same address are not affected. Kept in memory, per server instance.
 */
@Component
public class AttackGuard {

    /** Who is shut out, why, and until when. */
    public record Block(String address, String reason, Instant until) {}

    /* The audit log's name for events that belong to no account. Not a possible username. */
    private static final String NOBODY = "(network)";
    private static final int MAX_TRACKED = 100_000;
    private static final Duration SWEEP_EVERY = Duration.ofMinutes(5);
    private static final Logger log = LoggerFactory.getLogger(AttackGuard.class);

    private record State(int strikes, Instant windowStart, int blocks, Instant blockedUntil, String reason,
                         Instant lastSeen) {}

    private final ConcurrentHashMap<String, State> addresses = new ConcurrentHashMap<>();
    private final AttackGuardProperties properties;
    private final AuditLogService audit;
    private final Clock clock;
    private volatile Instant swept;

    @Autowired
    public AttackGuard(AttackGuardProperties properties, AuditLogService audit) {
        this(properties, audit, Clock.systemUTC());
    }

    AttackGuard(AttackGuardProperties properties, AuditLogService audit, Clock clock) {
        this.properties = properties;
        this.audit = audit;
        this.clock = clock;
        this.swept = clock.instant();
    }

    /** How much longer this address is shut out; zero if it is not. */
    public Duration blockedFor(String address) {
        State state = address == null ? null : addresses.get(address);
        Instant now = clock.instant();
        return state != null && state.blockedUntil().isAfter(now)
                ? Duration.between(now, state.blockedUntil()) : Duration.ZERO;
    }

    /** Counts something an honest visitor rarely does; enough of them in a short time block. */
    public void strike(String address, int weight, String reason) {
        if (address == null || properties.strikes() <= 0) {
            return;
        }
        Instant now = clock.instant();
        sweep(now);
        AtomicBoolean started = new AtomicBoolean();
        State after = addresses.compute(address, (key, old) -> {
            State state = old != null ? old : new State(0, now, 0, Instant.MIN, reason, now);
            if (state.blockedUntil().isAfter(now)) {
                return state;
            }
            boolean sameWindow = state.windowStart().plus(properties.window()).isAfter(now);
            int strikes = (sameWindow ? state.strikes() : 0) + weight;
            Instant windowStart = sameWindow ? state.windowStart() : now;
            if (strikes < properties.strikes()) {
                return new State(strikes, windowStart, state.blocks(), state.blockedUntil(), reason, now);
            }
            started.set(true);
            return new State(0, now, state.blocks() + 1, now.plus(length(state.blocks())), reason, now);
        });
        if (started.get()) {
            report(address, Duration.between(now, after.blockedUntil()), reason);
        }
    }

    /** Everyone shut out at the moment, the longest to go first. */
    public List<Block> blocked() {
        Instant now = clock.instant();
        return addresses.entrySet().stream()
                .filter(entry -> entry.getValue().blockedUntil().isAfter(now))
                .map(entry -> new Block(entry.getKey(), entry.getValue().reason(), entry.getValue().blockedUntil()))
                .sorted(Comparator.comparing(Block::until).reversed())
                .toList();
    }

    /* Doubles with each block of the same address, up to the longest allowed. */
    private Duration length(int earlierBlocks) {
        Duration length = properties.block().multipliedBy(1L << Math.min(earlierBlocks, 20));
        return length.compareTo(properties.maxBlock()) > 0 ? properties.maxBlock() : length;
    }

    private void report(String address, Duration length, String reason) {
        String detail = "Sign-in closed to this address for " + Math.max(1, length.toMinutes())
                + " minutes: " + reason;
        log.warn("SECURITY: {} ({})", detail, address);
        try {
            // Not logFailure: that also looks for an account to raise a fraud alert on
            audit.log(NOBODY, "ADDRESS_BLOCKED", detail, address, "FAILURE");
        } catch (RuntimeException e) {
            log.error("The block could not be written to the audit log", e);
        }
    }

    /*
     * An address is forgotten once the longest block's length has passed both since it last
     * misbehaved and since its block ended. Sooner, and a repeat offender would start afresh.
     */
    private void sweep(Instant now) {
        boolean due = swept.plus(SWEEP_EVERY).isBefore(now);
        if (!due && addresses.size() <= MAX_TRACKED) {
            return;
        }
        swept = now;
        addresses.values().removeIf(state -> state.blockedUntil().plus(properties.maxBlock()).isBefore(now)
                && state.lastSeen().plus(properties.maxBlock()).isBefore(now));
        if (addresses.size() > MAX_TRACKED) {
            // Flooded with addresses: drop the longest quiet half of those not blocked
            addresses.entrySet().stream()
                    .filter(entry -> !entry.getValue().blockedUntil().isAfter(now))
                    .sorted(Comparator.comparing(entry -> entry.getValue().lastSeen()))
                    .limit(addresses.size() / 2)
                    .map(Map.Entry::getKey)
                    .toList()
                    .forEach(addresses::remove);
        }
    }
}
