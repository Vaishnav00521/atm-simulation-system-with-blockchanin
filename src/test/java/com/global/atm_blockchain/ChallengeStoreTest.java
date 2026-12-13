package com.global.atm_blockchain;

import com.global.atm_blockchain.auth.ChallengeStore;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChallengeStoreTest {

    private final AtomicLong clock = new AtomicLong(Long.MAX_VALUE - 10); // about to wrap around
    private final ChallengeStore<String> store = new ChallengeStore<>(Duration.ofMinutes(5), clock::get);

    @Test
    void aChallengeIsUsedOnce() {
        String id = store.put("value");

        assertEquals(Optional.of("value"), store.take(id));
        assertEquals(Optional.empty(), store.take(id));
        assertEquals(Optional.empty(), store.take(null));
    }

    @Test
    void aChallengeExpiresAfterFiveMinutes() {
        String early = store.put("early");
        String late = store.put("late");

        clock.addAndGet(Duration.ofMinutes(5).toNanos() - 1);
        assertEquals(Optional.of("early"), store.take(early));
        clock.addAndGet(1);
        assertEquals(Optional.empty(), store.take(late));
    }
}
