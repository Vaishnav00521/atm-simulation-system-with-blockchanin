package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.config.properties.RateLimitProperties;
import com.global.atm_blockchain.exception.ApiException;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Map;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Token buckets kept in memory, so limits are per server instance. A bucket starts
 * full and refills steadily.
 */
@Component
public class RateLimits {

    private static final Duration IDLE = Duration.ofMinutes(30);
    // Each visitor holds several. Sized so that tens of thousands of people at once stay below it.
    private static final int MAX_BUCKETS = 300_000;
    private static final Duration SOONEST = Duration.ofSeconds(10);

    private record Entry(Bucket bucket, AtomicLong lastUsed, long keepNanos) {}

    private final ConcurrentHashMap<String, Entry> buckets = new ConcurrentHashMap<>();
    private final AtomicLong lastEviction = new AtomicLong(System.nanoTime());
    private final RateLimitProperties properties;

    public RateLimits(RateLimitProperties properties) {
        this.properties = properties;
    }

    public RateLimitProperties properties() {
        return properties;
    }

    public ConsumptionProbe consume(String key, int capacity, Duration period) {
        return bucket(key, capacity, period).tryConsumeAndReturnRemaining(1);
    }

    /*
     * Guessing limits count failures per account. An attempt takes a token before the
     * secret is checked, so parallel guesses cannot slip through, and gives it back on success.
     */

    public void beginLogin(String username) {
        begin(loginKey(username), properties.failedLoginsPerAccountPer15Minutes(), Duration.ofMinutes(15),
                "Too many failed logins for this account. Try again later.");
    }

    public void loginSucceeded(String username) {
        refund(loginKey(username));
    }

    /** For two-factor codes and password confirmation. */
    public void beginConfirmation(String username) {
        begin(confirmationKey(username), properties.codeAttemptsPerAccountPer5Minutes(), Duration.ofMinutes(5),
                "Too many failed attempts. Try again in a few minutes.");
    }

    public void confirmationSucceeded(String username) {
        refund(confirmationKey(username));
    }

    private void begin(String key, int capacity, Duration period, String message) {
        if (!consume(key, capacity, period).isConsumed()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, message);
        }
    }

    private void refund(String key) {
        Entry entry = buckets.get(key);
        if (entry != null) {
            entry.bucket().addTokens(1);
        }
    }

    /**
     * What a per-address limit counts. One IPv6 subscriber holds a whole /64 and could use a
     * new address for every request, so the network is counted, not the address.
     */
    public static String addressKey(String address) {
        if (address == null || address.indexOf(':') < 0) {
            return address;
        }
        try {
            byte[] bytes = InetAddress.getByName(address).getAddress(); // a literal: nothing is looked up
            return bytes.length == 16 ? HexFormat.of().formatHex(bytes, 0, 8) + "/64" : address;
        } catch (UnknownHostException e) {
            return address;
        }
    }

    // Database names are case-insensitive, so the limit must be too
    private static String loginKey(String username) {
        return "login-failures|" + username.toLowerCase(Locale.ROOT);
    }

    private static String confirmationKey(String username) {
        return "confirmation-failures|" + username.toLowerCase(Locale.ROOT);
    }

    private Bucket bucket(String key, int capacity, Duration period) {
        evictIdle();
        Entry entry = buckets.computeIfAbsent(key, ignored -> new Entry(Bucket.builder()
                .addLimit(limit -> limit.capacity(capacity).refillGreedy(capacity, period))
                .build(), new AtomicLong(),
                // A daily bucket dropped after half an hour would hand the whole allowance back
                Math.max(IDLE.toNanos(), period.toNanos())));
        entry.lastUsed().set(System.nanoTime());
        return entry.bucket();
    }

    private void evictIdle() {
        long now = System.nanoTime();
        long last = lastEviction.get();
        // Never again within a few seconds, however full: otherwise every request that arrived
        // while one clean-up was running would start another
        long since = now - last;
        boolean due = since > Duration.ofMinutes(5).toNanos()
                || (since > SOONEST.toNanos() && buckets.size() > MAX_BUCKETS);
        if (due && lastEviction.compareAndSet(last, now)) {
            buckets.values().removeIf(entry -> now - entry.lastUsed().get() > entry.keepNanos());
            if (buckets.size() > MAX_BUCKETS) {
                // Flooded with keys. Drop the longest unused half: clearing everything would let
                // a flood wipe the count of someone's failed logins.
                buckets.entrySet().stream()
                        .sorted(Comparator.comparingLong(e -> e.getValue().lastUsed().get()))
                        .limit(buckets.size() / 2)
                        .map(Map.Entry::getKey)
                        .toList()
                        .forEach(buckets::remove);
            }
        }
    }
}
