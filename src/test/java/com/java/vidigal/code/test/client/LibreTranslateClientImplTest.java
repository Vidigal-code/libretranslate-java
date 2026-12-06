package com.java.vidigal.code.test.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.java.vidigal.code.client.CircuitBreaker;
import com.java.vidigal.code.client.LibreTranslateClientImpl;
import com.java.vidigal.code.exception.LibreTranslateApiException;
import com.java.vidigal.code.exception.LibreTranslateException;
import com.java.vidigal.code.request.Translation;
import com.java.vidigal.code.request.TranslationRequest;
import com.java.vidigal.code.request.TranslationResponse;
import com.java.vidigal.code.test.support.StubLibreTranslateServer;
import com.java.vidigal.code.utilities.config.LibreTranslateConfig;
import com.java.vidigal.code.utilities.config.LibreTranslateConfigBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LibreTranslateClientImplTest {

    private static final TranslationRequest HELLO = new TranslationRequest(List.of("Hello"), "es", "en");
    private static final String SERVER_ERROR = "{\"error\":\"model crashed\"}";

    private StubLibreTranslateServer server;
    private LibreTranslateClientImpl client;

    @BeforeEach
    void startServer() {
        server = new StubLibreTranslateServer();
    }

    @AfterEach
    void stopServer() {
        if (client != null) {
            client.close();
        }
        server.close();
    }

    /**
     * A configuration that never waits: instant retries, no cooldown and a breaker that stays closed.
     */
    private LibreTranslateConfigBuilder fastConfig() {
        return LibreTranslateConfig.builder()
                .apiUrl(server.baseUrl())
                .maxRequestsPerSecond(100)
                .rateLimitCooldown(0)
                .retryStrategy(attempt -> 1)
                .circuitBreakerFailureThreshold(100);
    }

    private LibreTranslateClientImpl clientWith(LibreTranslateConfigBuilder builder) {
        client = new LibreTranslateClientImpl(builder.build());
        return client;
    }

    @Test
    void translatesEveryTextInOrder() throws LibreTranslateException {
        TranslationRequest request = new TranslationRequest(List.of("Hello", "World"), "es", "en");

        TranslationResponse response = clientWith(fastConfig()).translate(request);

        assertEquals(List.of(new Translation("[es] Hello", null), new Translation("[es] World", null)),
                response.translations());
    }

    @Test
    void sendsTheRequestInTheFormatExpectedByTheApi() throws LibreTranslateException {
        clientWith(fastConfig().apiKey("secret-key")).translate(HELLO);

        JsonNode body = server.translateRequests().getFirst();
        assertEquals("Hello", body.path("q").path(0).asText());
        assertEquals("en", body.path("source").asText());
        assertEquals("es", body.path("target").asText());
        assertEquals("text", body.path("format").asText());
        assertEquals("secret-key", body.path("api_key").asText());
    }

    @Test
    void omitsTheApiKeyWhenNoneIsConfigured() throws LibreTranslateException {
        clientWith(fastConfig()).translate(HELLO);

        assertFalse(server.translateRequests().getFirst().has("api_key"));
    }

    @Test
    void asksTheApiToDetectTheLanguageWhenNoSourceIsGiven() throws LibreTranslateException {
        TranslationRequest request = new TranslationRequest(List.of("Hello", "World"), "es", null);

        TranslationResponse response = clientWith(fastConfig()).translate(request);

        assertEquals("auto", server.translateRequests().getFirst().path("source").asText());
        assertEquals(List.of("en", "en"),
                response.translations().stream().map(Translation::detectedSourceLanguage).toList());
    }

    @Test
    void readsADetectedLanguageReportedAsASingleObject() throws LibreTranslateException {
        server.enqueueTranslateResponse(200,
                "{\"translatedText\":\"Hola\",\"detectedLanguage\":{\"confidence\":83,\"language\":\"en\"}}");

        TranslationResponse response = clientWith(fastConfig()).translate(HELLO);

        assertEquals(List.of(new Translation("Hola", "en")), response.translations());
    }

    @Test
    void retriesTransientServerErrorsUntilTheApiRecovers() throws LibreTranslateException {
        server.enqueueTranslateResponse(503, SERVER_ERROR).enqueueTranslateResponse(500, SERVER_ERROR);

        TranslationResponse response = clientWith(fastConfig().maxRetries(3)).translate(HELLO);

        assertEquals("[es] Hello", response.translations().getFirst().text());
        assertEquals(3, server.translateRequestCount());
        assertEquals(1, client.getMonitoringStats().successCount());
        assertEquals(0, client.getMonitoringStats().failureCount());
    }

    @Test
    void retriesWhenTheApiReportsItsRateLimit() throws LibreTranslateException {
        server.enqueueTranslateResponse(429, "{\"error\":\"Slowdown: 1 per 1 second\"}");

        clientWith(fastConfig()).translate(HELLO);

        assertEquals(2, server.translateRequestCount());
    }

    @Test
    void failsOnceAfterExhaustingTheRetries() {
        for (int i = 0; i < 3; i++) {
            server.enqueueTranslateResponse(503, SERVER_ERROR);
        }
        clientWith(fastConfig().maxRetries(2));

        LibreTranslateApiException failure = assertThrows(LibreTranslateApiException.class, () -> client.translate(HELLO));

        assertEquals(503, failure.getStatusCode());
        assertTrue(failure.getMessage().contains("model crashed"), failure.getMessage());
        assertEquals(3, server.translateRequestCount());
        LibreTranslateClientImpl.MonitoringStats stats = client.getMonitoringStats();
        assertEquals(1, stats.failureCount());
        assertEquals(1L, stats.errorTypeCounts().get("HTTP_503"));
    }

    @Test
    void doesNotRetryWhenRetriesAreDisabled() {
        server.enqueueTranslateResponse(503, SERVER_ERROR);
        clientWith(fastConfig().enableRetry(false));

        assertThrows(LibreTranslateApiException.class, () -> client.translate(HELLO));

        assertEquals(1, server.translateRequestCount());
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 403, 404})
    void doesNotRetryClientErrors(int status) {
        server.enqueueTranslateResponse(status, "{\"error\":\"Invalid API key\"}");
        clientWith(fastConfig());

        LibreTranslateApiException failure = assertThrows(LibreTranslateApiException.class, () -> client.translate(HELLO));

        assertEquals(status, failure.getStatusCode());
        assertTrue(failure.getMessage().contains("Invalid API key"), failure.getMessage());
        assertEquals(1, server.translateRequestCount());
    }

    @Test
    void reportsANonJsonErrorBody() {
        server.enqueueTranslateResponse(400, "<html>Bad Gateway</html>");
        clientWith(fastConfig());

        LibreTranslateApiException failure = assertThrows(LibreTranslateApiException.class, () -> client.translate(HELLO));

        assertTrue(failure.getMessage().contains("Bad Gateway"), failure.getMessage());
    }

    @Test
    void rejectsAMalformedSuccessResponse() {
        server.enqueueTranslateResponse(200, "not json");
        clientWith(fastConfig());

        assertThrows(LibreTranslateApiException.class, () -> client.translate(HELLO));
        assertEquals(1, server.translateRequestCount());
    }

    @Test
    void rejectsAResponseWithTheWrongNumberOfTranslations() {
        server.enqueueTranslateResponse(200, "{\"translatedText\":[\"Hola\",\"Mundo\"]}");
        clientWith(fastConfig());

        LibreTranslateApiException failure = assertThrows(LibreTranslateApiException.class, () -> client.translate(HELLO));

        assertTrue(failure.getMessage().contains("2 translations for 1 texts"), failure.getMessage());
    }

    @Test
    void wrapsNetworkFailures() {
        clientWith(fastConfig().enableRetry(false));
        server.close();

        LibreTranslateException failure = assertThrows(LibreTranslateException.class, () -> client.translate(HELLO));

        assertInstanceOf(IOException.class, failure.getCause());
        assertEquals(1, client.getMonitoringStats().failureCount());
    }

    @Test
    void timesOutWhenTheApiIsTooSlow() {
        server.holdTranslateResponses();
        clientWith(fastConfig().socketTimeout(100).enableRetry(false));

        LibreTranslateException failure = assertThrows(LibreTranslateException.class, () -> client.translate(HELLO));

        assertInstanceOf(HttpTimeoutException.class, failure.getCause());
        assertEquals(1L, client.getMonitoringStats().errorTypeCounts().get("HttpTimeoutException"));
    }

    @Test
    void answersRepeatedRequestsFromTheCache() throws LibreTranslateException {
        clientWith(fastConfig().enableCache(true));

        TranslationResponse first = client.translate(HELLO);
        TranslationResponse second = client.translate(new TranslationRequest(List.of("Hello"), "es", "en"));

        assertEquals(first, second);
        assertEquals(1, server.translateRequestCount());
        LibreTranslateClientImpl.CacheMonitoringStats cacheStats = client.getMonitoringStats().cacheStats();
        assertEquals(1, cacheStats.cacheHits());
        assertEquals(1, cacheStats.cacheMisses());
        assertEquals(1, cacheStats.cacheSize());
    }

    @Test
    void doesNotConfuseBatchesThatConcatenateToTheSameText() throws LibreTranslateException {
        clientWith(fastConfig().enableCache(true));

        client.translate(new TranslationRequest(List.of("ab", "c"), "es", "en"));
        TranslationResponse response = client.translate(new TranslationRequest(List.of("a", "bc"), "es", "en"));

        assertEquals(List.of("[es] a", "[es] bc"), response.translations().stream().map(Translation::text).toList());
        assertEquals(2, server.translateRequestCount());
    }

    @Test
    void exposesNoCacheStatisticsWhenCachingIsDisabled() {
        clientWith(fastConfig());

        assertNull(client.getMonitoringStats().cacheStats());
        assertTrue(client.getCache().isEmpty());
    }

    @Test
    void stopsCallingTheApiOnceTheCircuitBreakerOpens() {
        server.enqueueTranslateResponse(503, SERVER_ERROR).enqueueTranslateResponse(503, SERVER_ERROR);
        clientWith(fastConfig().enableRetry(false).circuitBreakerFailureThreshold(2));

        assertThrows(LibreTranslateApiException.class, () -> client.translate(HELLO));
        assertThrows(LibreTranslateApiException.class, () -> client.translate(HELLO));
        LibreTranslateException rejected = assertThrows(LibreTranslateException.class, () -> client.translate(HELLO));

        assertTrue(rejected.getMessage().contains("circuit breaker is open"), rejected.getMessage());
        assertEquals(2, server.translateRequestCount());
        assertEquals(CircuitBreaker.State.OPEN, client.getMonitoringStats().circuitBreakerState());
    }

    @Test
    void keepsServingCachedTranslationsWhileTheCircuitBreakerIsOpen() throws LibreTranslateException {
        clientWith(fastConfig().enableRetry(false).enableCache(true).circuitBreakerFailureThreshold(1));
        TranslationResponse cached = client.translate(HELLO);
        server.enqueueTranslateResponse(503, SERVER_ERROR);
        TranslationRequest other = new TranslationRequest(List.of("Bye"), "es", "en");
        assertThrows(LibreTranslateApiException.class, () -> client.translate(other));

        assertEquals(cached, client.translate(HELLO));
    }

    @Test
    void closesTheCircuitBreakerWhenTheProbeAfterTheResetTimeoutSucceeds() throws LibreTranslateException {
        server.enqueueTranslateResponse(503, SERVER_ERROR);
        clientWith(fastConfig().enableRetry(false).circuitBreakerFailureThreshold(1).circuitBreakerResetTimeoutMillis(0));
        assertThrows(LibreTranslateApiException.class, () -> client.translate(HELLO));
        assertEquals(CircuitBreaker.State.OPEN, client.getMonitoringStats().circuitBreakerState());

        assertEquals("[es] Hello", client.translate(HELLO).translations().getFirst().text());
        assertEquals(CircuitBreaker.State.CLOSED, client.getMonitoringStats().circuitBreakerState());
    }

    @Test
    void clientErrorsDoNotOpenTheCircuitBreaker() {
        server.enqueueTranslateResponse(400, "{\"error\":\"xx is not supported\"}");
        clientWith(fastConfig().circuitBreakerFailureThreshold(1));

        assertThrows(LibreTranslateApiException.class, () -> client.translate(HELLO));

        assertEquals(CircuitBreaker.State.CLOSED, client.getMonitoringStats().circuitBreakerState());
    }

    @Test
    void translatesAsynchronously() {
        CompletableFuture<TranslationResponse> future = clientWith(fastConfig()).translateAsync(HELLO);

        assertEquals("[es] Hello", future.join().translations().getFirst().text());
    }

    @Test
    void completesTheFutureExceptionallyWhenTheTranslationFails() {
        server.enqueueTranslateResponse(400, "{\"error\":\"bad request\"}");
        CompletableFuture<TranslationResponse> future = clientWith(fastConfig()).translateAsync(HELLO);

        CompletionException failure = assertThrows(CompletionException.class, future::join);

        LibreTranslateApiException cause = assertInstanceOf(LibreTranslateApiException.class, failure.getCause());
        assertEquals(400, cause.getStatusCode());
    }

    @Test
    void reportsAnInterruptedTranslation() {
        clientWith(fastConfig());
        Thread.currentThread().interrupt();
        try {
            LibreTranslateException failure = assertThrows(LibreTranslateException.class, () -> client.translate(HELLO));

            assertEquals("Translation interrupted", failure.getMessage());
            assertTrue(Thread.currentThread().isInterrupted(), "the interrupt flag must be preserved");
        } finally {
            Thread.interrupted();
        }
        assertEquals(0, server.translateRequestCount());
    }

    @Test
    void appliesAReloadedConfiguration() throws LibreTranslateException {
        clientWith(fastConfig());
        client.translate(HELLO);

        client.reloadConfig(fastConfig().apiKey("rotated-key").enableCache(true).build());
        client.translate(HELLO);
        client.translate(HELLO);

        assertEquals(2, server.translateRequestCount());
        assertEquals("rotated-key", server.translateRequests().getLast().path("api_key").asText());
        assertTrue(client.getCache().isPresent());
    }

    @Test
    void dropsTheCacheWhenAReloadedConfigurationDisablesIt() throws LibreTranslateException {
        clientWith(fastConfig().enableCache(true));
        client.translate(HELLO);

        client.reloadConfig(fastConfig().build());
        client.translate(HELLO);

        assertTrue(client.getCache().isEmpty());
        assertEquals(2, server.translateRequestCount());
    }

    @Test
    void rejectsInvalidArguments() {
        clientWith(fastConfig());

        assertThrows(IllegalArgumentException.class, () -> new LibreTranslateClientImpl(null));
        assertThrows(IllegalArgumentException.class, () -> client.translate(null));
        assertThrows(IllegalArgumentException.class, () -> client.translateAsync(null));
        assertThrows(IllegalArgumentException.class, () -> client.reloadConfig(null));
    }

    @Test
    void cannotBeUsedAfterBeingClosed() {
        clientWith(fastConfig().closedThreadAuto(true));

        client.close();

        assertDoesNotThrow(client::close);
        assertThrows(IllegalStateException.class, () -> client.translate(HELLO));
        assertThrows(IllegalStateException.class, () -> client.translateAsync(HELLO));
    }
}
