package com.java.vidigal.code.test;

import com.java.vidigal.code.LibreTranslatePlugin;
import com.java.vidigal.code.client.LibreTranslateClient;
import com.java.vidigal.code.exception.LibreTranslateException;
import com.java.vidigal.code.language.LanguageRegistry;
import com.java.vidigal.code.request.Translation;
import com.java.vidigal.code.request.TranslationRequest;
import com.java.vidigal.code.request.TranslationResponse;
import com.java.vidigal.code.test.support.StubLibreTranslateServer;
import com.java.vidigal.code.utilities.config.LibreTranslateConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LibreTranslatePluginTest {

    private final FakeClient client = new FakeClient();
    private final LibreTranslatePlugin plugin = new LibreTranslatePlugin(client, new LanguageRegistry());

    @Test
    void translatesATextWithAnExplicitSourceLanguage() throws LibreTranslateException {
        assertEquals("<Hello>", plugin.translateText("Hello", "es", "en"));
        assertEquals(new TranslationRequest(List.of("Hello"), "es", "en"), client.lastRequest());
    }

    @Test
    void detectsTheSourceLanguageWhenNoneIsGiven() throws LibreTranslateException {
        plugin.translateText("Hello", "es");
        plugin.translate("Hello", "fr");

        assertEquals(List.of("auto", "auto"), client.requests.stream().map(TranslationRequest::sourceLang).toList());
    }

    @Test
    void acceptsLanguageCodesInAnyCaseAndSendsTheCanonicalCode() throws LibreTranslateException {
        plugin.translateText("Hello", "PT-br", "EN");

        assertEquals("pt-BR", client.lastRequest().targetLang());
        assertEquals("en", client.lastRequest().sourceLang());
    }

    @Test
    void translatesABatchInOrder() throws LibreTranslateException {
        assertEquals(List.of("<Hello>", "<World>"), plugin.translateBatch(List.of("Hello", "World"), "es", "en"));
        assertEquals(1, client.requests.size());
    }

    @Test
    void translatesAsynchronously() throws LibreTranslateException {
        assertEquals("<Hello>", plugin.translateTextAsync("Hello", "es").join());
        assertEquals("<Hello>", plugin.translateTextAsync("Hello", "es", "en").join());
        assertEquals(List.of("<a>", "<b>"), plugin.translateBatchAsync(List.of("a", "b"), "es", "en").join());
    }

    @Test
    void rejectsAnUnsupportedTargetLanguage() {
        LibreTranslateException failure = assertThrows(LibreTranslateException.class,
                () -> plugin.translateText("Hello", "xx"));

        assertEquals("Unsupported target language: xx", failure.getMessage());
        assertTrue(client.requests.isEmpty());
    }

    @Test
    void rejectsAutoAsTargetLanguage() {
        assertThrows(LibreTranslateException.class, () -> plugin.translateText("Hello", "auto"));
    }

    @Test
    void rejectsAnUnsupportedSourceLanguage() {
        LibreTranslateException failure = assertThrows(LibreTranslateException.class,
                () -> plugin.translateTextAsync("Hello", "es", "xx"));

        assertEquals("Unsupported source language: xx", failure.getMessage());
        assertTrue(client.requests.isEmpty());
    }

    @Test
    void acceptsALanguageAddedToTheRegistry() throws LibreTranslateException {
        plugin.getLanguageRegistry().addLanguage("xx");

        assertEquals("<Hello>", plugin.translateText("Hello", "xx"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void rejectsABlankText(String text) {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> plugin.translateText(text, "es"));

        assertEquals("Text to translate must not be null or empty", failure.getMessage());
    }

    @ParameterizedTest
    @NullAndEmptySource
    void rejectsABlankTargetLanguage(String targetLang) {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> plugin.translateText("Hello", targetLang));

        assertEquals("Target language must not be null or empty", failure.getMessage());
    }

    @ParameterizedTest
    @NullAndEmptySource
    void rejectsAnEmptyBatch(List<String> texts) {
        assertThrows(IllegalArgumentException.class, () -> plugin.translateBatch(texts, "es", "en"));
    }

    @Test
    void rejectsABatchWithABlankText() {
        List<String> texts = List.of("Hello", " ");

        assertThrows(IllegalArgumentException.class, () -> plugin.translateBatch(texts, "es", "en"));
    }

    @Test
    void rejectsABatchLargerThanTheMaximum() {
        List<String> texts = Collections.nCopies(LibreTranslatePlugin.MAX_BATCH_SIZE + 1, "Hello");

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> plugin.translateBatch(texts, "es", "en"));

        assertEquals("Batch size exceeds maximum of 50", failure.getMessage());
    }

    @Test
    void failsWhenTheClientReturnsTheWrongNumberOfTranslations() {
        client.responder = request -> new TranslationResponse(List.of());

        LibreTranslateException failure = assertThrows(LibreTranslateException.class,
                () -> plugin.translateText("Hello", "es"));
        assertEquals("Invalid translation count: expected 1, got 0", failure.getMessage());

        CompletableFuture<List<String>> future = startAsyncBatch();
        CompletionException asyncFailure = assertThrows(CompletionException.class, future::join);
        assertInstanceOf(LibreTranslateException.class, asyncFailure.getCause());
    }

    private CompletableFuture<List<String>> startAsyncBatch() {
        try {
            return plugin.translateBatchAsync(List.of("Hello"), "es", "en");
        } catch (LibreTranslateException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void closesItsClient() {
        plugin.shutdown();

        assertTrue(client.closed);
    }

    @Test
    void exposesNoCacheOrStatisticsForACustomClient() {
        assertSame(client, plugin.getClient());
        assertTrue(plugin.getAllCache().isEmpty());
        assertNull(plugin.getMonitoringStats());
        plugin.clearCache();
    }

    @Test
    void translatesAgainstARealHttpEndpointAndManagesTheCache() throws LibreTranslateException {
        try (StubLibreTranslateServer server = new StubLibreTranslateServer();
             LibreTranslatePlugin httpPlugin = new LibreTranslatePlugin(LibreTranslateConfig.builder()
                     .apiUrl(server.baseUrl() + "/translate")
                     .enableCache(true)
                     .build())) {

            assertEquals("[es] Hello", httpPlugin.translateText("Hello", "es", "en"));
            assertEquals("[es] Hello", httpPlugin.translateText("Hello", "es", "en"));

            assertEquals(1, server.translateRequestCount());
            assertEquals(1, httpPlugin.getAllCache().size());
            assertNotNull(httpPlugin.getMonitoringStats());

            httpPlugin.clearCache();
            assertTrue(httpPlugin.getAllCache().isEmpty());
        }
    }

    @Test
    void createsAPluginFromAUrlWithOrWithoutAnApiKey() throws LibreTranslateException {
        try (StubLibreTranslateServer server = new StubLibreTranslateServer();
             LibreTranslatePlugin anonymous = new LibreTranslatePlugin(server.baseUrl(), null);
             LibreTranslatePlugin authenticated = new LibreTranslatePlugin(server.baseUrl(), "secret-key")) {

            anonymous.translateText("Hello", "es");
            authenticated.translateText("Hello", "es");

            assertTrue(server.translateRequests().getFirst().path("api_key").isMissingNode());
            assertEquals("secret-key", server.translateRequests().getLast().path("api_key").asText());
        }
    }

    /**
     * A client that wraps every text in angle brackets and remembers the requests it received.
     */
    private static final class FakeClient implements LibreTranslateClient {

        private final List<TranslationRequest> requests = new ArrayList<>();
        private Function<TranslationRequest, TranslationResponse> responder = request -> new TranslationResponse(
                request.texts().stream().map(text -> new Translation("<" + text + ">", null)).toList());
        private boolean closed;

        @Override
        public TranslationResponse translate(TranslationRequest request) {
            requests.add(request);
            return responder.apply(request);
        }

        @Override
        public CompletableFuture<TranslationResponse> translateAsync(TranslationRequest request) {
            return CompletableFuture.completedFuture(translate(request));
        }

        @Override
        public void close() {
            closed = true;
        }

        private TranslationRequest lastRequest() {
            return requests.getLast();
        }
    }
}
