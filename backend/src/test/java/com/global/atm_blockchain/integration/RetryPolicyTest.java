package com.global.atm_blockchain.integration;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class RetryPolicyTest {

    @Test
    void waitsGrowThenStopAtSixHours() {
        assertEquals(Duration.ofSeconds(30), RetryPolicy.wait(1, 0, null));
        assertEquals(Duration.ofMinutes(2), RetryPolicy.wait(2, 0, null));
        assertEquals(Duration.ofMinutes(10), RetryPolicy.wait(3, 0, null));
        assertEquals(Duration.ofHours(1), RetryPolicy.wait(4, 0, null));
        assertEquals(Duration.ofHours(6), RetryPolicy.wait(5, 0, null));
        assertEquals(Duration.ofHours(6), RetryPolicy.wait(7, 0, null));
    }

    @Test
    void theSpreadIsAtMostAFifthLonger() {
        assertEquals(Duration.ofSeconds(36), RetryPolicy.wait(1, 1.0, null));
        assertEquals(Duration.ofSeconds(132), RetryPolicy.wait(2, 0.5, null));
        for (int attempt = 1; attempt <= 8; attempt++) {
            Duration base = RetryPolicy.wait(attempt, 0, null);
            Duration most = RetryPolicy.wait(attempt, 1, null);
            assertTrue(most.compareTo(base.multipliedBy(6).dividedBy(5).plusMillis(1)) <= 0);
        }
    }

    @Test
    void whatTheReceiverAsksForIsHonouredButNeverBeyondSixHours() {
        assertEquals(Duration.ofMinutes(20), RetryPolicy.wait(1, 0, Duration.ofMinutes(20)));
        assertEquals(Duration.ofSeconds(30), RetryPolicy.wait(1, 0, Duration.ofSeconds(5)));
        assertEquals(Duration.ofHours(6), RetryPolicy.wait(1, 0, Duration.ofDays(3)));
    }

    @Test
    void onlyAnswersThatMightChangeAreWorthAnotherTry() {
        for (int status : new int[]{0, 401, 403, 408, 425, 429, 500, 502, 503, 504}) {
            assertTrue(RetryPolicy.worthRetrying(status), "status " + status);
        }
        for (int status : new int[]{400, 404, 409, 410, 413, 422}) {
            assertFalse(RetryPolicy.worthRetrying(status), "status " + status);
        }
    }
}
