package com.java.vidigal.code.test.ratelimit;

import com.java.vidigal.code.utilities.ratelimit.TokenBucketRateLimiter;
import com.java.vidigal.code.utilities.ratelimit.TokenBucketRateLimiter.RateLimiterStats;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(10)
class TokenBucketRateLimiterTest {

    @Test
    void startsWithAFullBucket() {
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(5, 0);

        RateLimiterStats stats = limiter.getStats();

        assertEquals(5, stats.currentTokens());
        assertEquals(5, stats.capacity());
    }

    @Test
    void grantsOnlyAsManyTokensAsTheBucketHolds() {
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(1, 0);

        assertTrue(limiter.tryAcquire());
        assertFalse(limiter.tryAcquire());
    }

    @Test
    void blocksUntilATokenIsRefilled() throws InterruptedException {
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(10, 0);
        for (int i = 0; i < 10; i++) {
            limiter.acquire();
        }

        long start = System.nanoTime();
        limiter.acquire();
        Duration waited = Duration.ofNanos(System.nanoTime() - start);

        assertTrue(waited.toMillis() >= 50, "waited only " + waited);
        assertTrue(limiter.getStats().refillCount() > 0);
    }

    @Test
    void pausesEveryAcquisitionDuringACooldown() throws InterruptedException {
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(100, 200);

        limiter.startCooldown();

        assertFalse(limiter.tryAcquire());
        long start = System.nanoTime();
        limiter.acquire();
        Duration waited = Duration.ofNanos(System.nanoTime() - start);
        assertTrue(waited.toMillis() >= 150, "waited only " + waited);
    }

    @Test
    void appliesANewRateAtRuntime() {
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(10, 0);

        limiter.update(2, 0);

        RateLimiterStats stats = limiter.getStats();
        assertEquals(2, stats.capacity());
        assertEquals(2, stats.currentTokens());
    }

    @Test
    void neverGrantsMoreTokensThanAvailableUnderContention() {
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(1, 0);
        AtomicInteger granted = new AtomicInteger();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 50; i++) {
                executor.submit(() -> {
                    if (limiter.tryAcquire()) {
                        granted.incrementAndGet();
                    }
                });
            }
        }

        assertEquals(1, granted.get());
    }

    @Test
    void stopsWaitingWhenInterrupted() {
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(1, 0);
        assertTrue(limiter.tryAcquire());
        Thread.currentThread().interrupt();

        assertThrows(InterruptedException.class, limiter::acquire);
    }

    @Test
    void rejectsInvalidSettings() {
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(1, 0);

        assertThrows(IllegalArgumentException.class, () -> new TokenBucketRateLimiter(0, 0));
        assertThrows(IllegalArgumentException.class, () -> new TokenBucketRateLimiter(1, -1));
        assertThrows(IllegalArgumentException.class, () -> limiter.update(0, 0));
        assertThrows(IllegalArgumentException.class, () -> limiter.update(1, -1));
    }
}
