package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.exception.ApiException;
import org.springframework.http.HttpStatus;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/** Pending passkey ceremonies: each may be answered once, and only for a while. */
public class ChallengeStore<T> {

    private static final int MAX_PENDING = 10_000;

    private record Pending<T>(T value, long expiresAt) {}

    private final ConcurrentHashMap<String, Pending<T>> pending = new ConcurrentHashMap<>();
    private final long lifetimeNanos;
    private final LongSupplier nanoTime;

    public ChallengeStore(Duration lifetime, LongSupplier nanoTime) {
        this.lifetimeNanos = lifetime.toNanos();
        this.nanoTime = nanoTime;
    }

    public String put(T value) {
        long now = nanoTime.getAsLong();
        pending.values().removeIf(entry -> entry.expiresAt() - now <= 0);
        if (pending.size() >= MAX_PENDING) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Too many sign-ins in progress. Try again shortly.");
        }
        String id = Tokens.random();
        pending.put(id, new Pending<>(value, now + lifetimeNanos));
        return id;
    }

    public Optional<T> take(String id) {
        Pending<T> entry = id == null ? null : pending.remove(id);
        return entry == null || entry.expiresAt() - nanoTime.getAsLong() <= 0
                ? Optional.empty()
                : Optional.of(entry.value());
    }
}
