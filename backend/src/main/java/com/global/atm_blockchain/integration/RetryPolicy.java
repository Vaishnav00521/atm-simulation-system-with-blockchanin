package com.global.atm_blockchain.integration;

import java.time.Duration;

/** When to try an event again, and which answers are worth trying again for. */
public final class RetryPolicy {

    /** After the first failure 30 seconds, then 2 minutes, 10 minutes, an hour, and 6 hours from then on. */
    private static final Duration[] WAITS = {
            Duration.ofSeconds(30), Duration.ofMinutes(2), Duration.ofMinutes(10), Duration.ofHours(1),
            Duration.ofHours(6)};
    static final Duration LONGEST = Duration.ofHours(6);
    /** Up to a fifth longer, so that events that failed together do not all come back together. */
    static final double JITTER = 0.2;

    private RetryPolicy() {}

    /**
     * @param attemptsMade how many tries have failed so far (1 after the first)
     * @param random       a number from 0 up to 1, for the spread
     * @param retryAfter   what a 429 asked for, or null
     */
    public static Duration wait(int attemptsMade, double random, Duration retryAfter) {
        Duration base = WAITS[Math.min(Math.max(attemptsMade, 1), WAITS.length) - 1];
        Duration jittered = base.plusMillis((long) (base.toMillis() * JITTER * random));
        if (retryAfter != null && retryAfter.compareTo(jittered) > 0) {
            jittered = retryAfter.compareTo(LONGEST) > 0 ? LONGEST : retryAfter;
        }
        return jittered;
    }

    /**
     * Whether another try could end differently. A refusal of the event itself (400, 422, and an unknown
     * link) never will; a wrong key (401, 403), a busy or broken receiver and a lost connection might.
     *
     * @param status the HTTP status, or 0 when there was no answer
     */
    public static boolean worthRetrying(int status) {
        return status == 0 || status == 401 || status == 403 || status == 408 || status == 425
                || status == 429 || status >= 500;
    }
}
