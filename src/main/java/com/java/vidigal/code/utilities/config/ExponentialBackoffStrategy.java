package com.java.vidigal.code.utilities.config;

/**
 * Exponential backoff: the delay for attempt {@code n} is
 * {@code baseDelayMillis * multiplier^(n-1)}, capped at {@code maxDelayMillis}.
 * <pre>{@code
 * RetryStrategy strategy = new ExponentialBackoffStrategy(100, 2.0, 10_000);
 * strategy.getNextDelay(3); // 400 ms
 * }</pre>
 */
public class ExponentialBackoffStrategy implements RetryStrategy {

    private final long baseDelayMillis;
    private final double multiplier;
    private final long maxDelayMillis;

    /**
     * @param baseDelayMillis the delay before the first retry, must be positive
     * @param multiplier      the growth factor applied per attempt, must be greater than 1.0
     * @param maxDelayMillis  the upper bound for any delay, must be at least {@code baseDelayMillis}
     * @throws IllegalArgumentException if any parameter is invalid
     */
    public ExponentialBackoffStrategy(long baseDelayMillis, double multiplier, long maxDelayMillis) {
        if (baseDelayMillis <= 0) {
            throw new IllegalArgumentException("Base delay must be positive");
        }
        if (multiplier <= 1.0) {
            throw new IllegalArgumentException("Multiplier must be greater than 1.0");
        }
        if (maxDelayMillis < baseDelayMillis) {
            throw new IllegalArgumentException("Maximum delay must be at least equal to base delay");
        }
        this.baseDelayMillis = baseDelayMillis;
        this.multiplier = multiplier;
        this.maxDelayMillis = maxDelayMillis;
    }

    /**
     * {@inheritDoc}
     *
     * @throws IllegalArgumentException if attempt is not positive
     */
    @Override
    public long getNextDelay(int attempt) {
        if (attempt <= 0) {
            throw new IllegalArgumentException("Attempt number must be positive");
        }
        double delay = baseDelayMillis * Math.pow(multiplier, attempt - 1.0);
        return delay >= maxDelayMillis ? maxDelayMillis : (long) delay;
    }
}
