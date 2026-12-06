package com.java.vidigal.code.utilities.config;

import java.net.URI;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

/**
 * Immutable configuration of the LibreTranslate client, created with {@link #builder()} or
 * loaded from the environment with {@link #fromProperties()}.
 */
public final class LibreTranslateConfig {

    private static final String PROPERTY_PREFIX = "libretranslate.";

    private final String apiUrl;
    private final URI translateUri;
    private final String apiKey;
    private final int connectionTimeout;
    private final int socketTimeout;
    private final int maxRequestsPerSecond;
    private final int maxRetries;
    private final long rateLimitCooldown;
    private final boolean retryEnabled;
    private final RetryStrategy retryStrategy;
    private final boolean cacheEnabled;
    private final int maxCacheSize;
    private final long cacheTtlMillis;
    private final long cleanupIntervalMillis;
    private final boolean persistentCacheEnabled;
    private final String persistentCachePath;
    private final boolean closedThreadAuto;
    private final int circuitBreakerFailureThreshold;
    private final long circuitBreakerResetTimeoutMillis;

    LibreTranslateConfig(LibreTranslateConfigBuilder builder) {
        this.apiUrl = builder.getApiUrl();
        this.translateUri = ApiEndpoints.translate(apiUrl);
        this.apiKey = builder.getApiKey();
        this.connectionTimeout = builder.getConnectionTimeout();
        this.socketTimeout = builder.getSocketTimeout();
        this.maxRequestsPerSecond = builder.getMaxRequestsPerSecond();
        this.maxRetries = builder.getMaxRetries();
        this.rateLimitCooldown = builder.getRateLimitCooldown();
        this.retryEnabled = builder.isRetryEnabled();
        this.retryStrategy = builder.getRetryStrategy();
        this.cacheEnabled = builder.isCacheEnabled();
        this.maxCacheSize = builder.getMaxCacheSize();
        this.cacheTtlMillis = builder.getCacheTtlMillis();
        this.cleanupIntervalMillis = builder.getCleanupIntervalMillis();
        this.persistentCacheEnabled = builder.isPersistentCacheEnabled();
        this.persistentCachePath = builder.getPersistentCachePath();
        this.closedThreadAuto = builder.isClosedThreadAuto();
        this.circuitBreakerFailureThreshold = builder.getCircuitBreakerFailureThreshold();
        this.circuitBreakerResetTimeoutMillis = builder.getCircuitBreakerResetTimeoutMillis();
    }

    /**
     * @return a new builder with default values
     */
    public static LibreTranslateConfigBuilder builder() {
        return new LibreTranslateConfigBuilder();
    }

    /**
     * Loads the configuration from system properties, falling back to environment variables.
     * <p>
     * A property such as {@code libretranslate.api.url} maps to the environment variable
     * {@code LIBRETRANSLATE_API_URL}. Supported properties (all prefixed with {@code libretranslate.}):
     * {@code api.url} (required), {@code api.key}, {@code connection.timeout}, {@code socket.timeout},
     * {@code max.requests.per.second}, {@code max.retries}, {@code rate.limit.cooldown},
     * {@code retry.enabled}, {@code cache.enabled}, {@code cache.max.size}, {@code cache.ttl.millis},
     * {@code cleanup.interval.millis}, {@code persistent.cache.enabled}, {@code persistent.cache.path},
     * {@code closed.thread.auto}, {@code circuit.breaker.failure.threshold} and
     * {@code circuit.breaker.reset.timeout.millis}. The legacy {@code auth.key} is still read
     * when {@code api.key} is absent.
     * </p>
     *
     * @return the configuration
     * @throws IllegalArgumentException if the API URL is missing or any value is invalid
     */
    public static LibreTranslateConfig fromProperties() {
        LibreTranslateConfigBuilder builder = builder();

        read("api.url").ifPresent(builder::apiUrl);
        read("api.key").or(() -> read("auth.key")).ifPresent(builder::apiKey);
        read("connection.timeout", Integer::parseInt).ifPresent(builder::connectionTimeout);
        read("socket.timeout", Integer::parseInt).ifPresent(builder::socketTimeout);
        read("max.requests.per.second", Integer::parseInt).ifPresent(builder::maxRequestsPerSecond);
        read("max.retries", Integer::parseInt).ifPresent(builder::maxRetries);
        read("rate.limit.cooldown", Long::parseLong).ifPresent(builder::rateLimitCooldown);
        read("retry.enabled", Boolean::parseBoolean).ifPresent(builder::enableRetry);
        read("cache.enabled", Boolean::parseBoolean).ifPresent(builder::enableCache);
        read("cache.max.size", Integer::parseInt).ifPresent(builder::maxCacheSize);
        read("cache.ttl.millis", Long::parseLong).ifPresent(builder::cacheTtlMillis);
        read("cleanup.interval.millis", Long::parseLong).ifPresent(builder::cleanupIntervalMillis);
        read("persistent.cache.enabled", Boolean::parseBoolean).ifPresent(enabled ->
                builder.enablePersistentCache(enabled, read("persistent.cache.path").orElse(null)));
        read("closed.thread.auto", Boolean::parseBoolean).ifPresent(builder::closedThreadAuto);
        read("circuit.breaker.failure.threshold", Integer::parseInt)
                .ifPresent(builder::circuitBreakerFailureThreshold);
        read("circuit.breaker.reset.timeout.millis", Long::parseLong)
                .ifPresent(builder::circuitBreakerResetTimeoutMillis);

        return builder.build();
    }

    private static Optional<String> read(String name) {
        String key = PROPERTY_PREFIX + name;
        String value = System.getProperty(key);
        if (value == null) {
            value = System.getenv(key.replace('.', '_').toUpperCase(Locale.ROOT));
        }
        return Optional.ofNullable(value).map(String::strip).filter(text -> !text.isEmpty());
    }

    private static <T> Optional<T> read(String name, Function<String, T> parser) {
        return read(name).map(value -> {
            try {
                return parser.apply(value);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "Invalid value for " + PROPERTY_PREFIX + name + ": " + value, e);
            }
        });
    }

    /**
     * @return the API URL exactly as configured
     */
    public String getApiUrl() {
        return apiUrl;
    }

    /**
     * @return the resolved URI of the {@code /translate} endpoint
     */
    public URI getTranslateUri() {
        return translateUri;
    }

    /**
     * @return the API key, or {@code null} when the instance does not require one
     */
    public String getApiKey() {
        return apiKey;
    }

    /**
     * @return the connection timeout in milliseconds
     */
    public int getConnectionTimeout() {
        return connectionTimeout;
    }

    /**
     * @return the per request timeout in milliseconds
     */
    public int getSocketTimeout() {
        return socketTimeout;
    }

    /**
     * @return the maximum number of requests sent per second
     */
    public int getMaxRequestsPerSecond() {
        return maxRequestsPerSecond;
    }

    /**
     * @return the maximum number of retries after the first attempt
     */
    public int getMaxRetries() {
        return maxRetries;
    }

    /**
     * @return how long, in milliseconds, requests are paused after a 429 response
     */
    public long getRateLimitCooldown() {
        return rateLimitCooldown;
    }

    /**
     * @return whether transient failures are retried
     */
    public boolean isRetryEnabled() {
        return retryEnabled;
    }

    /**
     * @return the strategy that computes the delay between retries
     */
    public RetryStrategy getRetryStrategy() {
        return retryStrategy;
    }

    /**
     * @return whether translations are cached in memory
     */
    public boolean isCacheEnabled() {
        return cacheEnabled;
    }

    /**
     * @return the maximum number of cached translations
     */
    public int getMaxCacheSize() {
        return maxCacheSize;
    }

    /**
     * @return the time-to-live of cache entries in milliseconds; 0 means entries never expire
     */
    public long getCacheTtlMillis() {
        return cacheTtlMillis;
    }

    /**
     * @return the interval, in milliseconds, of the cache maintenance task
     */
    public long getCleanupIntervalMillis() {
        return cleanupIntervalMillis;
    }

    /**
     * @return whether the cache is persisted to disk
     */
    public boolean isPersistentCacheEnabled() {
        return persistentCacheEnabled;
    }

    /**
     * @return the cache file path, or {@code null} when persistence is disabled
     */
    public String getPersistentCachePath() {
        return persistentCachePath;
    }

    /**
     * @return whether the client is closed automatically by a JVM shutdown hook
     */
    public boolean isClosedThreadAuto() {
        return closedThreadAuto;
    }

    /**
     * @return the number of consecutive failures that opens the circuit breaker
     */
    public int getCircuitBreakerFailureThreshold() {
        return circuitBreakerFailureThreshold;
    }

    /**
     * @return how long, in milliseconds, the circuit breaker stays open before probing the API again
     */
    public long getCircuitBreakerResetTimeoutMillis() {
        return circuitBreakerResetTimeoutMillis;
    }
}
