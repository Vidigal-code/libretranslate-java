package com.java.vidigal.code.utilities.ratelimit;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * A thread-safe token bucket rate limiter.
 * <p>
 * The bucket holds up to {@code maxRequestsPerSecond} tokens and is refilled continuously at that
 * rate. {@link #acquire()} blocks until a token is available. {@link #startCooldown()} pauses the
 * limiter for the configured cooldown, which is how the client backs off after the API reports
 * that its own rate limit was exceeded.
 * </p>
 */
public class TokenBucketRateLimiter {

    private static final long NANOS_PER_SECOND = TimeUnit.SECONDS.toNanos(1);

    private final ReentrantLock lock = new ReentrantLock();

    private long capacity;
    private long refillIntervalNanos;
    private long cooldownNanos;
    private long tokens;
    private long lastRefillNanos;
    private long blockedUntilNanos;
    private long refillCount;

    /**
     * @param maxRequestsPerSecond the bucket capacity and refill rate, must be positive
     * @param cooldownMillis       how long {@link #startCooldown()} pauses the limiter, must be non-negative
     * @throws IllegalArgumentException if any parameter is invalid
     */
    public TokenBucketRateLimiter(long maxRequestsPerSecond, long cooldownMillis) {
        validate(maxRequestsPerSecond, cooldownMillis);
        long now = System.nanoTime();
        this.capacity = maxRequestsPerSecond;
        this.refillIntervalNanos = NANOS_PER_SECOND / maxRequestsPerSecond;
        this.cooldownNanos = TimeUnit.MILLISECONDS.toNanos(cooldownMillis);
        this.tokens = maxRequestsPerSecond;
        this.lastRefillNanos = now;
        this.blockedUntilNanos = now;
    }

    /**
     * Changes the rate and cooldown at runtime.
     *
     * @param maxRequestsPerSecond the new capacity and refill rate, must be positive
     * @param cooldownMillis       the new cooldown, must be non-negative
     * @throws IllegalArgumentException if any parameter is invalid
     */
    public void update(long maxRequestsPerSecond, long cooldownMillis) {
        validate(maxRequestsPerSecond, cooldownMillis);
        lock.lock();
        try {
            refill(System.nanoTime());
            capacity = maxRequestsPerSecond;
            refillIntervalNanos = NANOS_PER_SECOND / maxRequestsPerSecond;
            cooldownNanos = TimeUnit.MILLISECONDS.toNanos(cooldownMillis);
            tokens = Math.min(tokens, capacity);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Takes a token, waiting for the bucket to be refilled or for a cooldown to end if necessary.
     *
     * @throws InterruptedException if the thread is interrupted before or while waiting
     */
    public void acquire() throws InterruptedException {
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        long waitNanos = takeTokenOrGetWaitNanos();
        while (waitNanos > 0) {
            TimeUnit.NANOSECONDS.sleep(waitNanos);
            waitNanos = takeTokenOrGetWaitNanos();
        }
    }

    /**
     * Takes a token only if one is immediately available.
     *
     * @return {@code true} if a token was taken
     */
    public boolean tryAcquire() {
        return takeTokenOrGetWaitNanos() == 0;
    }

    /**
     * Empties the bucket and blocks every acquisition for the configured cooldown.
     */
    public void startCooldown() {
        lock.lock();
        try {
            long now = System.nanoTime();
            tokens = 0;
            lastRefillNanos = now + cooldownNanos;
            blockedUntilNanos = now + cooldownNanos;
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return a snapshot of the limiter state
     */
    public RateLimiterStats getStats() {
        lock.lock();
        try {
            refill(System.nanoTime());
            return new RateLimiterStats(tokens, capacity, refillCount);
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return 0 if a token was taken, otherwise how long to wait before trying again
     */
    private long takeTokenOrGetWaitNanos() {
        lock.lock();
        try {
            long waitNanos = nanosUntilTokenAvailable();
            if (waitNanos > 0) {
                return waitNanos;
            }
            tokens--;
            return 0;
        } finally {
            lock.unlock();
        }
    }

    private long nanosUntilTokenAvailable() {
        long now = System.nanoTime();
        if (now - blockedUntilNanos < 0) {
            return blockedUntilNanos - now;
        }
        refill(now);
        return tokens > 0 ? 0 : refillIntervalNanos - (now - lastRefillNanos);
    }

    private void refill(long now) {
        long newTokens = (now - lastRefillNanos) / refillIntervalNanos;
        if (newTokens <= 0) {
            return;
        }
        refillCount++;
        if (tokens + newTokens >= capacity) {
            tokens = capacity;
            lastRefillNanos = now;
        } else {
            tokens += newTokens;
            lastRefillNanos += newTokens * refillIntervalNanos;
        }
    }

    private static void validate(long maxRequestsPerSecond, long cooldownMillis) {
        if (maxRequestsPerSecond <= 0) {
            throw new IllegalArgumentException("Max requests per second must be positive");
        }
        if (cooldownMillis < 0) {
            throw new IllegalArgumentException("Cooldown period must be non-negative");
        }
    }

    /**
     * Snapshot of the limiter state.
     *
     * @param currentTokens the number of tokens currently available
     * @param capacity      the maximum number of tokens the bucket can hold
     * @param refillCount   how many times the bucket was refilled
     */
    public record RateLimiterStats(long currentTokens, long capacity, long refillCount) {
    }
}
