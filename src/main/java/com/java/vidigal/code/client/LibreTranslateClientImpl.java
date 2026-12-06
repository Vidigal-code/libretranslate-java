package com.java.vidigal.code.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.vidigal.code.exception.LibreTranslateApiException;
import com.java.vidigal.code.exception.LibreTranslateException;
import com.java.vidigal.code.request.TranslationRequest;
import com.java.vidigal.code.request.TranslationResponse;
import com.java.vidigal.code.utilities.cache.TranslationCache;
import com.java.vidigal.code.utilities.config.LibreTranslateConfig;
import com.java.vidigal.code.utilities.ratelimit.TokenBucketRateLimiter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Default {@link LibreTranslateClient}: a thread-safe client that wraps every call to the API with
 * a cache, a circuit breaker, a rate limiter and retries with backoff.
 * <p>
 * A request is first answered from the cache when possible, so cached translations remain
 * available while the API is down. Otherwise the circuit breaker decides whether the API may be
 * called, and each attempt waits for the rate limiter. Network errors and the statuses 429, 500,
 * 502, 503 and 504 are retried; any other API error fails immediately.
 * </p>
 */
public final class LibreTranslateClientImpl implements LibreTranslateClient {

    private static final Logger logger = LoggerFactory.getLogger(LibreTranslateClientImpl.class);

    private static final int TOO_MANY_REQUESTS = 429;
    private static final Set<Integer> RETRYABLE_STATUS_CODES = Set.of(TOO_MANY_REQUESTS, 500, 502, 503, 504);
    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(30);

    private static final Set<LibreTranslateClientImpl> AUTO_CLOSED_INSTANCES = ConcurrentHashMap.newKeySet();
    private static final AtomicBoolean SHUTDOWN_HOOK_REGISTERED = new AtomicBoolean();

    private final HttpClient httpClient;
    private final boolean ownsHttpClient;
    private final TranslateApiGateway gateway;
    private final TokenBucketRateLimiter rateLimiter;
    private final CircuitBreaker circuitBreaker;
    private final ClientMetrics metrics = new ClientMetrics();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final AtomicBoolean closed = new AtomicBoolean();

    private final AtomicReference<LibreTranslateConfig> config;
    private final AtomicReference<TranslationCache> cache;

    /**
     * Creates a client that owns its HTTP client and closes it with {@link #close()}.
     *
     * @param config the client configuration
     * @throws IllegalArgumentException if config is {@code null}
     */
    public LibreTranslateClientImpl(LibreTranslateConfig config) {
        this(requireConfig(config), newHttpClient(config), new ObjectMapper(), true);
    }

    /**
     * Creates a client on top of a caller supplied HTTP client, which is never closed by this class.
     *
     * @param config       the client configuration
     * @param httpClient   the HTTP client used to call the API
     * @param objectMapper the JSON mapper used to write requests and read responses
     * @throws IllegalArgumentException if config is {@code null}
     */
    public LibreTranslateClientImpl(LibreTranslateConfig config, HttpClient httpClient, ObjectMapper objectMapper) {
        this(requireConfig(config), httpClient, objectMapper, false);
    }

    private LibreTranslateClientImpl(LibreTranslateConfig config, HttpClient httpClient, ObjectMapper objectMapper,
                                     boolean ownsHttpClient) {
        this.config = new AtomicReference<>(config);
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
        this.ownsHttpClient = ownsHttpClient;
        this.gateway = new TranslateApiGateway(httpClient, Objects.requireNonNull(objectMapper, "objectMapper"));
        this.rateLimiter = new TokenBucketRateLimiter(config.getMaxRequestsPerSecond(), config.getRateLimitCooldown());
        this.circuitBreaker = new CircuitBreaker(
                config.getCircuitBreakerFailureThreshold(),
                Duration.ofMillis(config.getCircuitBreakerResetTimeoutMillis()));
        this.cache = new AtomicReference<>(createCache(config));
        if (config.isClosedThreadAuto()) {
            registerForAutoClose(this);
        }
    }

    private static LibreTranslateConfig requireConfig(LibreTranslateConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("Configuration cannot be null");
        }
        return config;
    }

    private static HttpClient newHttpClient(LibreTranslateConfig config) {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(config.getConnectionTimeout()))
                .build();
    }

    private static TranslationCache createCache(LibreTranslateConfig config) {
        if (!config.isCacheEnabled()) {
            return null;
        }
        return new TranslationCache(
                config.getCacheTtlMillis(),
                config.getMaxCacheSize(),
                config.getCleanupIntervalMillis(),
                config.isPersistentCacheEnabled() ? config.getPersistentCachePath() : null,
                Clock.systemUTC());
    }

    private static void registerForAutoClose(LibreTranslateClientImpl client) {
        AUTO_CLOSED_INSTANCES.add(client);
        if (SHUTDOWN_HOOK_REGISTERED.compareAndSet(false, true)) {
            Runtime.getRuntime().addShutdownHook(new Thread(
                    () -> List.copyOf(AUTO_CLOSED_INSTANCES).forEach(LibreTranslateClientImpl::close),
                    "libretranslate-client-shutdown"));
        }
    }

    @Override
    public TranslationResponse translate(TranslationRequest request) throws LibreTranslateException {
        requireUsable(request);

        TranslationCache currentCache = cache.get();
        if (currentCache != null) {
            Optional<TranslationResponse> cached = currentCache.get(request);
            if (cached.isPresent()) {
                return cached.get();
            }
        }
        if (!circuitBreaker.tryAcquirePermission()) {
            throw new LibreTranslateException("Service temporarily unavailable: circuit breaker is open");
        }

        long startNanos = System.nanoTime();
        try {
            TranslationResponse response = sendWithRetry(request);
            circuitBreaker.recordSuccess();
            metrics.recordSuccess(System.nanoTime() - startNanos);
            if (currentCache != null) {
                currentCache.put(request, response);
            }
            return response;
        } catch (LibreTranslateApiException e) {
            recordApiFailure(e, startNanos);
            throw e;
        } catch (IOException e) {
            recordFailure(e, startNanos);
            throw new LibreTranslateException("Translation request failed: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            recordFailure(e, startNanos);
            throw new LibreTranslateException("Translation interrupted", e);
        }
    }

    @Override
    public CompletableFuture<TranslationResponse> translateAsync(TranslationRequest request) {
        requireUsable(request);
        return CompletableFuture.supplyAsync(() -> {
            try {
                return translate(request);
            } catch (LibreTranslateException e) {
                throw new CompletionException(e);
            }
        }, executor);
    }

    /**
     * Applies a new configuration at runtime.
     * <p>
     * The rate limit, retry policy, timeouts per request, API URL and key take effect immediately.
     * The cache is recreated when any cache setting changes. The connection timeout and the
     * circuit breaker thresholds are fixed when the client is created.
     * </p>
     *
     * @param newConfig the new configuration
     * @throws IllegalArgumentException if newConfig is {@code null}
     */
    public synchronized void reloadConfig(LibreTranslateConfig newConfig) {
        LibreTranslateConfig previous = config.getAndSet(requireConfig(newConfig));
        rateLimiter.update(newConfig.getMaxRequestsPerSecond(), newConfig.getRateLimitCooldown());
        if (!sameCacheSettings(previous, newConfig)) {
            TranslationCache previousCache = cache.getAndSet(createCache(newConfig));
            if (previousCache != null) {
                previousCache.close();
            }
        }
    }

    /**
     * @return the translation cache, or empty when caching is disabled
     */
    public Optional<TranslationCache> getCache() {
        return Optional.ofNullable(cache.get());
    }

    /**
     * @return a snapshot of the client statistics
     */
    public MonitoringStats getMonitoringStats() {
        TranslationCache currentCache = cache.get();
        CacheMonitoringStats cacheStats = currentCache == null ? null : new CacheMonitoringStats(
                currentCache.getCacheHits(),
                currentCache.getCacheMisses(),
                currentCache.getCacheSize(),
                currentCache.getCacheHitRatio(),
                currentCache.getAllCache());
        return new MonitoringStats(
                cacheStats,
                rateLimiter.getStats(),
                metrics.successCount(),
                metrics.failureCount(),
                metrics.averageLatencyMillis(),
                metrics.errorTypeCounts(),
                circuitBreaker.getState());
    }

    /**
     * Waits for the in-flight asynchronous translations, then releases the executor, the cache
     * and, when it was created by this client, the HTTP client.
     */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        AUTO_CLOSED_INSTANCES.remove(this);
        shutdownExecutor();
        TranslationCache currentCache = cache.get();
        if (currentCache != null) {
            currentCache.close();
        }
        if (ownsHttpClient) {
            httpClient.close();
        }
    }

    private TranslationResponse sendWithRetry(TranslationRequest request)
            throws LibreTranslateApiException, IOException, InterruptedException {
        LibreTranslateConfig currentConfig = config.get();
        int maxAttempts = currentConfig.isRetryEnabled() ? currentConfig.getMaxRetries() + 1 : 1;
        for (int attempt = 1; ; attempt++) {
            rateLimiter.acquire();
            try {
                return gateway.translate(request, currentConfig);
            } catch (LibreTranslateApiException | IOException e) {
                if (isRateLimited(e)) {
                    rateLimiter.startCooldown();
                }
                if (attempt >= maxAttempts || !isRetryable(e)) {
                    throw e;
                }
                long delayMillis = currentConfig.getRetryStrategy().getNextDelay(attempt);
                logger.warn("Translation attempt {}/{} failed ({}), retrying in {} ms",
                        attempt, maxAttempts, e.getMessage(), delayMillis);
                Thread.sleep(delayMillis);
            }
        }
    }

    private static boolean isRateLimited(Exception e) {
        return e instanceof LibreTranslateApiException apiException && apiException.getStatusCode() == TOO_MANY_REQUESTS;
    }

    private static boolean isRetryable(Exception e) {
        if (e instanceof LibreTranslateApiException apiException) {
            return RETRYABLE_STATUS_CODES.contains(apiException.getStatusCode());
        }
        return true;
    }

    /**
     * A client error such as 400 or 403 proves that the API is reachable, so it does not count
     * against the circuit breaker.
     */
    private void recordApiFailure(LibreTranslateApiException e, long startNanos) {
        if (isRetryable(e)) {
            circuitBreaker.recordFailure();
        } else {
            circuitBreaker.recordSuccess();
        }
        metrics.recordFailure("HTTP_" + e.getStatusCode(), System.nanoTime() - startNanos);
    }

    private void recordFailure(Exception e, long startNanos) {
        circuitBreaker.recordFailure();
        metrics.recordFailure(e.getClass().getSimpleName(), System.nanoTime() - startNanos);
    }

    private void requireUsable(TranslationRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Translation request cannot be null");
        }
        if (closed.get()) {
            throw new IllegalStateException("Client is closed");
        }
    }

    private void shutdownExecutor() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(SHUTDOWN_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                logger.warn("Pending translations did not finish within {}, cancelling them", SHUTDOWN_TIMEOUT);
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private static boolean sameCacheSettings(LibreTranslateConfig left, LibreTranslateConfig right) {
        return left.isCacheEnabled() == right.isCacheEnabled()
                && left.getCacheTtlMillis() == right.getCacheTtlMillis()
                && left.getMaxCacheSize() == right.getMaxCacheSize()
                && left.getCleanupIntervalMillis() == right.getCleanupIntervalMillis()
                && left.isPersistentCacheEnabled() == right.isPersistentCacheEnabled()
                && Objects.equals(left.getPersistentCachePath(), right.getPersistentCachePath());
    }

    /**
     * Snapshot of the client statistics.
     *
     * @param cacheStats           cache statistics, or {@code null} when caching is disabled
     * @param rateLimiterStats     rate limiter statistics
     * @param successCount         number of translations answered by the API
     * @param failureCount         number of translations that failed
     * @param averageLatencyMillis average time spent per translation, retries included
     * @param errorTypeCounts      failures grouped by type, e.g. {@code HTTP_429} or {@code HttpTimeoutException}
     * @param circuitBreakerState  current state of the circuit breaker
     */
    public record MonitoringStats(
            CacheMonitoringStats cacheStats,
            TokenBucketRateLimiter.RateLimiterStats rateLimiterStats,
            long successCount,
            long failureCount,
            double averageLatencyMillis,
            Map<String, Long> errorTypeCounts,
            CircuitBreaker.State circuitBreakerState) {
    }

    /**
     * Snapshot of the cache statistics.
     *
     * @param cacheHits     number of lookups answered from the cache
     * @param cacheMisses   number of lookups that found no usable entry
     * @param cacheSize     current number of entries
     * @param cacheHitRatio ratio of hits to lookups, from 0.0 to 1.0
     * @param cacheEntries  the cached entries
     */
    public record CacheMonitoringStats(
            long cacheHits,
            long cacheMisses,
            int cacheSize,
            double cacheHitRatio,
            List<TranslationCache.CacheEntry> cacheEntries) {
    }
}
