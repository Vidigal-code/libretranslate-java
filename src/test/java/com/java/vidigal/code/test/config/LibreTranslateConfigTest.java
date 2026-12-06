package com.java.vidigal.code.test.config;

import com.java.vidigal.code.utilities.config.ExponentialBackoffStrategy;
import com.java.vidigal.code.utilities.config.LibreTranslateConfig;
import com.java.vidigal.code.utilities.config.LibreTranslateConfigBuilder;
import com.java.vidigal.code.utilities.config.RetryStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LibreTranslateConfigTest {

    private static final String API_URL = "https://translate.example.com";

    private final List<String> systemProperties = new ArrayList<>();

    private static LibreTranslateConfigBuilder builder() {
        return LibreTranslateConfig.builder().apiUrl(API_URL);
    }

    private void setProperty(String name, String value) {
        systemProperties.add(name);
        System.setProperty(name, value);
    }

    @AfterEach
    void clearSystemProperties() {
        systemProperties.forEach(System::clearProperty);
    }

    @Test
    void usesSensibleDefaults() {
        LibreTranslateConfig config = builder().build();

        assertEquals(API_URL, config.getApiUrl());
        assertEquals(URI.create(API_URL + "/translate"), config.getTranslateUri());
        assertNull(config.getApiKey());
        assertEquals(5_000, config.getConnectionTimeout());
        assertEquals(10_000, config.getSocketTimeout());
        assertEquals(10, config.getMaxRequestsPerSecond());
        assertEquals(3, config.getMaxRetries());
        assertEquals(5_000, config.getRateLimitCooldown());
        assertTrue(config.isRetryEnabled());
        assertInstanceOf(ExponentialBackoffStrategy.class, config.getRetryStrategy());
        assertFalse(config.isCacheEnabled());
        assertEquals(1_000, config.getMaxCacheSize());
        assertEquals(3_600_000, config.getCacheTtlMillis());
        assertEquals(1_800_000, config.getCleanupIntervalMillis());
        assertFalse(config.isPersistentCacheEnabled());
        assertNull(config.getPersistentCachePath());
        assertFalse(config.isClosedThreadAuto());
        assertEquals(5, config.getCircuitBreakerFailureThreshold());
        assertEquals(30_000, config.getCircuitBreakerResetTimeoutMillis());
    }

    @Test
    void keepsEveryCustomSetting() {
        RetryStrategy strategy = attempt -> 42;

        LibreTranslateConfig config = builder()
                .apiKey("secret-key")
                .connectionTimeout(1_000)
                .socketTimeout(2_000)
                .maxRequestsPerSecond(20)
                .maxRetries(5)
                .rateLimitCooldown(0)
                .enableRetry(false)
                .retryStrategy(strategy)
                .enableCache(true)
                .maxCacheSize(50)
                .cacheTtlMillis(60_000)
                .cleanupIntervalMillis(5_000)
                .enablePersistentCache(true, "cache.json")
                .closedThreadAuto(true)
                .circuitBreakerFailureThreshold(3)
                .circuitBreakerResetTimeoutMillis(1_500)
                .build();

        assertEquals("secret-key", config.getApiKey());
        assertEquals(1_000, config.getConnectionTimeout());
        assertEquals(2_000, config.getSocketTimeout());
        assertEquals(20, config.getMaxRequestsPerSecond());
        assertEquals(5, config.getMaxRetries());
        assertEquals(0, config.getRateLimitCooldown());
        assertFalse(config.isRetryEnabled());
        assertSame(strategy, config.getRetryStrategy());
        assertTrue(config.isCacheEnabled());
        assertEquals(50, config.getMaxCacheSize());
        assertEquals(60_000, config.getCacheTtlMillis());
        assertEquals(5_000, config.getCleanupIntervalMillis());
        assertTrue(config.isPersistentCacheEnabled());
        assertEquals("cache.json", config.getPersistentCachePath());
        assertTrue(config.isClosedThreadAuto());
        assertEquals(3, config.getCircuitBreakerFailureThreshold());
        assertEquals(1_500, config.getCircuitBreakerResetTimeoutMillis());
    }

    @Test
    void requiresAnApiUrl() {
        LibreTranslateConfigBuilder withoutUrl = LibreTranslateConfig.builder();

        assertThrows(IllegalArgumentException.class, withoutUrl::build);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "translate.example.com", "ftp://translate.example.com", "http://exa mple.com"})
    void rejectsAnInvalidApiUrl(String apiUrl) {
        LibreTranslateConfigBuilder builder = LibreTranslateConfig.builder();

        assertThrows(IllegalArgumentException.class, () -> builder.apiUrl(apiUrl));
    }

    @ParameterizedTest
    @NullAndEmptySource
    void rejectsABlankApiKey(String apiKey) {
        LibreTranslateConfigBuilder builder = builder();

        assertThrows(IllegalArgumentException.class, () -> builder.apiKey(apiKey));
    }

    @Test
    void rejectsValuesOutOfRange() {
        LibreTranslateConfigBuilder builder = builder();

        assertThrows(IllegalArgumentException.class, () -> builder.connectionTimeout(99));
        assertThrows(IllegalArgumentException.class, () -> builder.connectionTimeout(30_001));
        assertThrows(IllegalArgumentException.class, () -> builder.socketTimeout(99));
        assertThrows(IllegalArgumentException.class, () -> builder.socketTimeout(60_001));
        assertThrows(IllegalArgumentException.class, () -> builder.maxRequestsPerSecond(0));
        assertThrows(IllegalArgumentException.class, () -> builder.maxRequestsPerSecond(101));
        assertThrows(IllegalArgumentException.class, () -> builder.maxRetries(-1));
        assertThrows(IllegalArgumentException.class, () -> builder.maxRetries(6));
        assertThrows(IllegalArgumentException.class, () -> builder.rateLimitCooldown(-1));
        assertThrows(IllegalArgumentException.class, () -> builder.rateLimitCooldown(60_001));
        assertThrows(IllegalArgumentException.class, () -> builder.retryStrategy(null));
        assertThrows(IllegalArgumentException.class, () -> builder.maxCacheSize(0));
        assertThrows(IllegalArgumentException.class, () -> builder.cacheTtlMillis(-1));
        assertThrows(IllegalArgumentException.class, () -> builder.cleanupIntervalMillis(999));
        assertThrows(IllegalArgumentException.class, () -> builder.enablePersistentCache(true, " "));
        assertThrows(IllegalArgumentException.class, () -> builder.circuitBreakerFailureThreshold(0));
        assertThrows(IllegalArgumentException.class, () -> builder.circuitBreakerResetTimeoutMillis(-1));
    }

    @Test
    void loadsEverySettingFromSystemProperties() {
        setProperty("libretranslate.api.url", API_URL + "/translate");
        setProperty("libretranslate.api.key", "secret-key");
        setProperty("libretranslate.connection.timeout", "1000");
        setProperty("libretranslate.socket.timeout", "2000");
        setProperty("libretranslate.max.requests.per.second", "20");
        setProperty("libretranslate.max.retries", "1");
        setProperty("libretranslate.rate.limit.cooldown", "250");
        setProperty("libretranslate.retry.enabled", "false");
        setProperty("libretranslate.cache.enabled", "true");
        setProperty("libretranslate.cache.max.size", "50");
        setProperty("libretranslate.cache.ttl.millis", "60000");
        setProperty("libretranslate.cleanup.interval.millis", "5000");
        setProperty("libretranslate.persistent.cache.enabled", "true");
        setProperty("libretranslate.persistent.cache.path", "cache.json");
        setProperty("libretranslate.closed.thread.auto", "true");
        setProperty("libretranslate.circuit.breaker.failure.threshold", "3");
        setProperty("libretranslate.circuit.breaker.reset.timeout.millis", "1500");

        LibreTranslateConfig config = LibreTranslateConfig.fromProperties();

        assertEquals(URI.create(API_URL + "/translate"), config.getTranslateUri());
        assertEquals("secret-key", config.getApiKey());
        assertEquals(1_000, config.getConnectionTimeout());
        assertEquals(2_000, config.getSocketTimeout());
        assertEquals(20, config.getMaxRequestsPerSecond());
        assertEquals(1, config.getMaxRetries());
        assertEquals(250, config.getRateLimitCooldown());
        assertFalse(config.isRetryEnabled());
        assertTrue(config.isCacheEnabled());
        assertEquals(50, config.getMaxCacheSize());
        assertEquals(60_000, config.getCacheTtlMillis());
        assertEquals(5_000, config.getCleanupIntervalMillis());
        assertTrue(config.isPersistentCacheEnabled());
        assertEquals("cache.json", config.getPersistentCachePath());
        assertTrue(config.isClosedThreadAuto());
        assertEquals(3, config.getCircuitBreakerFailureThreshold());
        assertEquals(1_500, config.getCircuitBreakerResetTimeoutMillis());
    }

    @Test
    void stillReadsTheLegacyAuthKeyProperty() {
        setProperty("libretranslate.api.url", API_URL);
        setProperty("libretranslate.auth.key", "legacy-key");

        assertEquals("legacy-key", LibreTranslateConfig.fromProperties().getApiKey());
    }

    @Test
    void reportsThePropertyThatHoldsAnInvalidNumber() {
        setProperty("libretranslate.api.url", API_URL);
        setProperty("libretranslate.max.retries", "many");

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                LibreTranslateConfig::fromProperties);

        assertEquals("Invalid value for libretranslate.max.retries: many", failure.getMessage());
    }
}
