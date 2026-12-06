package com.java.vidigal.code.utilities.config;

/**
 * Fluent builder for {@link LibreTranslateConfig}. Every setter validates its argument eagerly.
 * <pre>{@code
 * LibreTranslateConfig config = LibreTranslateConfig.builder()
 *     .apiUrl("https://libretranslate.example.com")
 *     .apiKey(System.getenv("LIBRETRANSLATE_API_KEY"))
 *     .enableCache(true)
 *     .build();
 * }</pre>
 */
public class LibreTranslateConfigBuilder {

    static final int MIN_TIMEOUT_MILLIS = 100;
    static final int MAX_CONNECTION_TIMEOUT_MILLIS = 30_000;
    static final int MAX_SOCKET_TIMEOUT_MILLIS = 60_000;
    static final int MAX_REQUESTS_PER_SECOND = 100;
    static final int MAX_RETRIES = 5;
    static final long MAX_COOLDOWN_MILLIS = 60_000;
    static final long MIN_CLEANUP_INTERVAL_MILLIS = 1_000;

    private String apiUrl;
    private String apiKey;
    private int connectionTimeout = 5_000;
    private int socketTimeout = 10_000;
    private int maxRequestsPerSecond = 10;
    private int maxRetries = 3;
    private long rateLimitCooldown = 5_000;
    private boolean retryEnabled = true;
    private RetryStrategy retryStrategy = new ExponentialBackoffStrategy(1_000, 2.0, 30_000);
    private boolean cacheEnabled;
    private int maxCacheSize = 1_000;
    private long cacheTtlMillis = 3_600_000;
    private long cleanupIntervalMillis = 1_800_000;
    private boolean persistentCacheEnabled;
    private String persistentCachePath;
    private boolean closedThreadAuto;
    private int circuitBreakerFailureThreshold = 5;
    private long circuitBreakerResetTimeoutMillis = 30_000;

    /**
     * @param apiUrl the instance base URL (e.g. {@code https://host}) or its translate endpoint
     * @return this builder
     * @throws IllegalArgumentException if the URL is blank or not a valid HTTP(S) URL
     */
    public LibreTranslateConfigBuilder apiUrl(String apiUrl) {
        ApiEndpoints.translate(apiUrl);
        this.apiUrl = apiUrl;
        return this;
    }

    /**
     * Sets the API key. Instances that do not require a key simply must not call this method.
     *
     * @param apiKey the API key
     * @return this builder
     * @throws IllegalArgumentException if the key is null or blank
     */
    public LibreTranslateConfigBuilder apiKey(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("API key cannot be null or blank");
        }
        this.apiKey = apiKey;
        return this;
    }

    /**
     * @param connectionTimeout the connection timeout in milliseconds (100 to 30000)
     * @return this builder
     */
    public LibreTranslateConfigBuilder connectionTimeout(int connectionTimeout) {
        this.connectionTimeout = (int) requireInRange("Connection timeout", connectionTimeout,
                MIN_TIMEOUT_MILLIS, MAX_CONNECTION_TIMEOUT_MILLIS);
        return this;
    }

    /**
     * @param socketTimeout the per request timeout in milliseconds (100 to 60000)
     * @return this builder
     */
    public LibreTranslateConfigBuilder socketTimeout(int socketTimeout) {
        this.socketTimeout = (int) requireInRange("Socket timeout", socketTimeout,
                MIN_TIMEOUT_MILLIS, MAX_SOCKET_TIMEOUT_MILLIS);
        return this;
    }

    /**
     * @param maxRequestsPerSecond the maximum number of requests sent per second (1 to 100)
     * @return this builder
     */
    public LibreTranslateConfigBuilder maxRequestsPerSecond(int maxRequestsPerSecond) {
        this.maxRequestsPerSecond = (int) requireInRange("Max requests per second", maxRequestsPerSecond,
                1, MAX_REQUESTS_PER_SECOND);
        return this;
    }

    /**
     * @param maxRetries the maximum number of retries after the first attempt (0 to 5)
     * @return this builder
     */
    public LibreTranslateConfigBuilder maxRetries(int maxRetries) {
        this.maxRetries = (int) requireInRange("Max retries", maxRetries, 0, MAX_RETRIES);
        return this;
    }

    /**
     * @param rateLimitCooldown how long, in milliseconds, requests are paused after the API
     *                          answers 429 Too Many Requests (0 to 60000)
     * @return this builder
     */
    public LibreTranslateConfigBuilder rateLimitCooldown(long rateLimitCooldown) {
        this.rateLimitCooldown = requireInRange("Rate limit cooldown", rateLimitCooldown, 0, MAX_COOLDOWN_MILLIS);
        return this;
    }

    /**
     * @param retryEnabled whether transient failures are retried
     * @return this builder
     */
    public LibreTranslateConfigBuilder enableRetry(boolean retryEnabled) {
        this.retryEnabled = retryEnabled;
        return this;
    }

    /**
     * @param retryStrategy the strategy that computes the delay between retries
     * @return this builder
     * @throws IllegalArgumentException if the strategy is null
     */
    public LibreTranslateConfigBuilder retryStrategy(RetryStrategy retryStrategy) {
        if (retryStrategy == null) {
            throw new IllegalArgumentException("Retry strategy cannot be null");
        }
        this.retryStrategy = retryStrategy;
        return this;
    }

    /**
     * @param cacheEnabled whether translations are cached in memory
     * @return this builder
     */
    public LibreTranslateConfigBuilder enableCache(boolean cacheEnabled) {
        this.cacheEnabled = cacheEnabled;
        return this;
    }

    /**
     * @param maxCacheSize the maximum number of cached translations, must be positive
     * @return this builder
     */
    public LibreTranslateConfigBuilder maxCacheSize(int maxCacheSize) {
        if (maxCacheSize <= 0) {
            throw new IllegalArgumentException("Max cache size must be positive");
        }
        this.maxCacheSize = maxCacheSize;
        return this;
    }

    /**
     * @param cacheTtlMillis the time-to-live of cache entries in milliseconds; 0 disables expiration
     * @return this builder
     */
    public LibreTranslateConfigBuilder cacheTtlMillis(long cacheTtlMillis) {
        if (cacheTtlMillis < 0) {
            throw new IllegalArgumentException("Cache TTL must be non-negative");
        }
        this.cacheTtlMillis = cacheTtlMillis;
        return this;
    }

    /**
     * @param cleanupIntervalMillis the interval, in milliseconds, at which expired entries are
     *                              evicted and the persistent cache is flushed (at least 1000)
     * @return this builder
     */
    public LibreTranslateConfigBuilder cleanupIntervalMillis(long cleanupIntervalMillis) {
        if (cleanupIntervalMillis < MIN_CLEANUP_INTERVAL_MILLIS) {
            throw new IllegalArgumentException(
                    "Cleanup interval must be at least " + MIN_CLEANUP_INTERVAL_MILLIS + " ms");
        }
        this.cleanupIntervalMillis = cleanupIntervalMillis;
        return this;
    }

    /**
     * @param persistentCacheEnabled whether the cache is persisted to disk
     * @param persistentCachePath    the cache file path, required when persistence is enabled
     * @return this builder
     * @throws IllegalArgumentException if persistence is enabled without a path
     */
    public LibreTranslateConfigBuilder enablePersistentCache(boolean persistentCacheEnabled, String persistentCachePath) {
        if (persistentCacheEnabled && (persistentCachePath == null || persistentCachePath.isBlank())) {
            throw new IllegalArgumentException("Persistent cache path cannot be null or empty");
        }
        this.persistentCacheEnabled = persistentCacheEnabled;
        this.persistentCachePath = persistentCachePath;
        return this;
    }

    /**
     * @param closedThreadAuto whether the client is closed automatically by a JVM shutdown hook
     * @return this builder
     */
    public LibreTranslateConfigBuilder closedThreadAuto(boolean closedThreadAuto) {
        this.closedThreadAuto = closedThreadAuto;
        return this;
    }

    /**
     * @param failureThreshold the number of consecutive failures that opens the circuit breaker, must be positive
     * @return this builder
     */
    public LibreTranslateConfigBuilder circuitBreakerFailureThreshold(int failureThreshold) {
        if (failureThreshold <= 0) {
            throw new IllegalArgumentException("Circuit breaker failure threshold must be positive");
        }
        this.circuitBreakerFailureThreshold = failureThreshold;
        return this;
    }

    /**
     * @param resetTimeoutMillis how long, in milliseconds, the circuit breaker stays open before
     *                           letting a probe request through, must be non-negative
     * @return this builder
     */
    public LibreTranslateConfigBuilder circuitBreakerResetTimeoutMillis(long resetTimeoutMillis) {
        if (resetTimeoutMillis < 0) {
            throw new IllegalArgumentException("Circuit breaker reset timeout must be non-negative");
        }
        this.circuitBreakerResetTimeoutMillis = resetTimeoutMillis;
        return this;
    }

    /**
     * @return the immutable configuration
     * @throws IllegalArgumentException if the API URL is missing
     */
    public LibreTranslateConfig build() {
        return new LibreTranslateConfig(this);
    }

    private static long requireInRange(String name, long value, long min, long max) {
        if (value < min || value > max) {
            throw new IllegalArgumentException("%s must be between %d and %d".formatted(name, min, max));
        }
        return value;
    }

    String getApiUrl() {
        return apiUrl;
    }

    String getApiKey() {
        return apiKey;
    }

    int getConnectionTimeout() {
        return connectionTimeout;
    }

    int getSocketTimeout() {
        return socketTimeout;
    }

    int getMaxRequestsPerSecond() {
        return maxRequestsPerSecond;
    }

    int getMaxRetries() {
        return maxRetries;
    }

    long getRateLimitCooldown() {
        return rateLimitCooldown;
    }

    boolean isRetryEnabled() {
        return retryEnabled;
    }

    RetryStrategy getRetryStrategy() {
        return retryStrategy;
    }

    boolean isCacheEnabled() {
        return cacheEnabled;
    }

    int getMaxCacheSize() {
        return maxCacheSize;
    }

    long getCacheTtlMillis() {
        return cacheTtlMillis;
    }

    long getCleanupIntervalMillis() {
        return cleanupIntervalMillis;
    }

    boolean isPersistentCacheEnabled() {
        return persistentCacheEnabled;
    }

    String getPersistentCachePath() {
        return persistentCachePath;
    }

    boolean isClosedThreadAuto() {
        return closedThreadAuto;
    }

    int getCircuitBreakerFailureThreshold() {
        return circuitBreakerFailureThreshold;
    }

    long getCircuitBreakerResetTimeoutMillis() {
        return circuitBreakerResetTimeoutMillis;
    }
}
