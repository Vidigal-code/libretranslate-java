package com.java.vidigal.code.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;

/**
 * A thread-safe circuit breaker that stops calling an unhealthy service.
 * <p>
 * The breaker starts {@link State#CLOSED}. After {@code failureThreshold} consecutive failures it
 * becomes {@link State#OPEN} and rejects calls. Once the reset timeout has elapsed it becomes
 * {@link State#HALF_OPEN} and lets a single probe call through: a success closes the circuit, a
 * failure opens it again.
 * </p>
 * <p>
 * Every call allowed by {@link #tryAcquirePermission()} must be followed by exactly one of
 * {@link #recordSuccess()} or {@link #recordFailure()}.
 * </p>
 */
public class CircuitBreaker {

    private static final Logger logger = LoggerFactory.getLogger(CircuitBreaker.class);

    private final int failureThreshold;
    private final long resetTimeoutMillis;
    private final Clock clock;

    private State state = State.CLOSED;
    private int consecutiveFailures;
    private long openedAtMillis;
    private boolean probeInFlight;

    /**
     * @param failureThreshold the number of consecutive failures that opens the circuit, must be positive
     * @param resetTimeout     how long the circuit stays open before a probe is allowed, must not be negative
     * @throws IllegalArgumentException if any parameter is invalid
     */
    public CircuitBreaker(int failureThreshold, Duration resetTimeout) {
        this(failureThreshold, resetTimeout, Clock.systemUTC());
    }

    /**
     * @param failureThreshold the number of consecutive failures that opens the circuit, must be positive
     * @param resetTimeout     how long the circuit stays open before a probe is allowed, must not be negative
     * @param clock            the time source
     * @throws IllegalArgumentException if any parameter is invalid
     */
    public CircuitBreaker(int failureThreshold, Duration resetTimeout, Clock clock) {
        if (failureThreshold <= 0) {
            throw new IllegalArgumentException("Failure threshold must be positive");
        }
        if (resetTimeout == null || resetTimeout.isNegative()) {
            throw new IllegalArgumentException("Reset timeout must not be null or negative");
        }
        this.failureThreshold = failureThreshold;
        this.resetTimeoutMillis = resetTimeout.toMillis();
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Asks whether a call may be made now.
     *
     * @return {@code true} if the call is allowed
     */
    public synchronized boolean tryAcquirePermission() {
        if (state == State.OPEN && clock.millis() - openedAtMillis >= resetTimeoutMillis) {
            state = State.HALF_OPEN;
            probeInFlight = false;
            logger.info("Circuit breaker is half-open, allowing a probe request");
        }
        return switch (state) {
            case CLOSED -> true;
            case OPEN -> false;
            case HALF_OPEN -> {
                boolean allowed = !probeInFlight;
                probeInFlight = true;
                yield allowed;
            }
        };
    }

    /**
     * Records a successful call: the failure count is reset and the circuit is closed.
     */
    public synchronized void recordSuccess() {
        if (state != State.CLOSED) {
            logger.info("Circuit breaker closed after a successful request");
        }
        state = State.CLOSED;
        consecutiveFailures = 0;
        probeInFlight = false;
    }

    /**
     * Records a failed call, opening the circuit when the threshold is reached or a probe fails.
     */
    public synchronized void recordFailure() {
        consecutiveFailures++;
        if (state == State.HALF_OPEN || (state == State.CLOSED && consecutiveFailures >= failureThreshold)) {
            state = State.OPEN;
            openedAtMillis = clock.millis();
            probeInFlight = false;
            logger.warn("Circuit breaker opened after {} consecutive failures", consecutiveFailures);
        }
    }

    /**
     * @return the current state, without triggering any transition
     */
    public synchronized State getState() {
        return state;
    }

    /**
     * The circuit breaker states.
     */
    public enum State {
        /**
         * Calls are allowed.
         */
        CLOSED,
        /**
         * Calls are rejected.
         */
        OPEN,
        /**
         * A single probe call is allowed to test whether the service recovered.
         */
        HALF_OPEN
    }
}
