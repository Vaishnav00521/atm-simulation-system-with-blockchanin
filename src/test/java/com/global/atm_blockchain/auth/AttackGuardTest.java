package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.config.properties.AttackGuardProperties;
import com.global.atm_blockchain.security.AuditLogService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** Counting strikes over time, which only a clock of the test's own can show. */
class AttackGuardTest {

    private static final String THEM = "203.0.113.9";

    private Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    };
    private final AuditLogService audit = mock(AuditLogService.class);

    private AttackGuard guard(int strikes) {
        return new AttackGuard(new AttackGuardProperties(strikes, Duration.ofMinutes(10),
                Duration.ofMinutes(15), Duration.ofHours(1)), audit, clock);
    }

    private void later(Duration time) {
        now = now.plus(time);
    }

    private static void strike(AttackGuard guard, int times) {
        for (int i = 0; i < times; i++) {
            guard.strike(THEM, 1, "guessing");
        }
    }

    @Test
    void onlyEnoughStrikesCloseTogetherBlock() {
        AttackGuard guard = guard(3);
        strike(guard, 2);
        later(Duration.ofMinutes(11));
        strike(guard, 2);
        assertEquals(Duration.ZERO, guard.blockedFor(THEM));

        strike(guard, 1);
        assertEquals(Duration.ofMinutes(15), guard.blockedFor(THEM));
        assertEquals(Duration.ZERO, guard.blockedFor("203.0.113.10"));
        verify(audit).log(any(), eq("ADDRESS_BLOCKED"), any(), eq(THEM), eq("FAILURE"));
    }

    @Test
    void aBlockRunsOutAndTheNextOneIsLongerUpToALimit() {
        AttackGuard guard = guard(3);
        for (int minutes : new int[]{15, 30, 60, 60}) {
            strike(guard, 3);
            assertEquals(Duration.ofMinutes(minutes), guard.blockedFor(THEM));
            later(Duration.ofMinutes(minutes).plusSeconds(1));
            assertEquals(Duration.ZERO, guard.blockedFor(THEM));
        }
        verify(audit, times(4)).log(any(), any(), any(), any(), any());
    }

    @Test
    void strikingWhileBlockedDoesNotExtendTheBlock() {
        AttackGuard guard = guard(3);
        strike(guard, 3);
        later(Duration.ofMinutes(5));
        strike(guard, 30);
        assertEquals(Duration.ofMinutes(10), guard.blockedFor(THEM));
        assertEquals(1, guard.blocked().size());
    }

    @Test
    void zeroStrikesSwitchesBlockingOff() {
        AttackGuard guard = guard(0);
        strike(guard, 100);
        assertTrue(guard.blocked().isEmpty());
    }
}
