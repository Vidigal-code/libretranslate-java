package com.java.vidigal.code.test.client;

import com.java.vidigal.code.client.CircuitBreaker;
import com.java.vidigal.code.client.CircuitBreaker.State;
import com.java.vidigal.code.test.support.MutableClock;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CircuitBreakerTest {

    private static final Duration RESET_TIMEOUT = Duration.ofSeconds(30);

    private final MutableClock clock = new MutableClock();
    private final CircuitBreaker breaker = new CircuitBreaker(2, RESET_TIMEOUT, clock);

    @Test
    void allowsCallsWhileClosed() {
        assertEquals(State.CLOSED, breaker.getState());
        assertTrue(breaker.tryAcquirePermission());
    }

    @Test
    void opensAfterTheThresholdOfConsecutiveFailures() {
        breaker.recordFailure();
        assertTrue(breaker.tryAcquirePermission());

        breaker.recordFailure();

        assertEquals(State.OPEN, breaker.getState());
        assertFalse(breaker.tryAcquirePermission());
    }

    @Test
    void aSuccessResetsTheFailureCount() {
        breaker.recordFailure();
        breaker.recordSuccess();
        breaker.recordFailure();

        assertEquals(State.CLOSED, breaker.getState());
    }

    @Test
    void allowsASingleProbeOnceTheResetTimeoutHasElapsed() {
        open();
        clock.advance(RESET_TIMEOUT.minusMillis(1));
        assertFalse(breaker.tryAcquirePermission());

        clock.advance(Duration.ofMillis(1));

        assertTrue(breaker.tryAcquirePermission());
        assertEquals(State.HALF_OPEN, breaker.getState());
        assertFalse(breaker.tryAcquirePermission(), "only one probe may be in flight");
    }

    @Test
    void closesWhenTheProbeSucceeds() {
        open();
        clock.advance(RESET_TIMEOUT);
        breaker.tryAcquirePermission();

        breaker.recordSuccess();

        assertEquals(State.CLOSED, breaker.getState());
        assertTrue(breaker.tryAcquirePermission());
    }

    @Test
    void reopensWhenTheProbeFails() {
        open();
        clock.advance(RESET_TIMEOUT);
        breaker.tryAcquirePermission();

        breaker.recordFailure();

        assertEquals(State.OPEN, breaker.getState());
        assertFalse(breaker.tryAcquirePermission());
        clock.advance(RESET_TIMEOUT);
        assertTrue(breaker.tryAcquirePermission());
    }

    @Test
    void rejectsInvalidSettings() {
        assertThrows(IllegalArgumentException.class, () -> new CircuitBreaker(0, RESET_TIMEOUT));
        assertThrows(IllegalArgumentException.class, () -> new CircuitBreaker(1, null));
        Duration negative = Duration.ofMillis(-1);
        assertThrows(IllegalArgumentException.class, () -> new CircuitBreaker(1, negative));
    }

    private void open() {
        breaker.recordFailure();
        breaker.recordFailure();
    }
}
