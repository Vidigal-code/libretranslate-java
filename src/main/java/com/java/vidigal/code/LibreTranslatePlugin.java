package com.java.vidigal.code;

import com.java.vidigal.code.builder.TranslationRequestBuilder;
import com.java.vidigal.code.client.LibreTranslateClient;
import com.java.vidigal.code.client.LibreTranslateClientImpl;
import com.java.vidigal.code.exception.LibreTranslateException;
import com.java.vidigal.code.language.Language;
import com.java.vidigal.code.language.LanguageRegistry;
import com.java.vidigal.code.request.Translation;
import com.java.vidigal.code.request.TranslationRequest;
import com.java.vidigal.code.request.TranslationResponse;
import com.java.vidigal.code.utilities.cache.TranslationCache;
import com.java.vidigal.code.utilities.config.LibreTranslateConfig;
import com.java.vidigal.code.utilities.config.LibreTranslateConfigBuilder;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Facade for translating texts with the LibreTranslate API.
 * <p>
 * Language codes are validated against a {@link LanguageRegistry} and may be given in any case.
 * The plugin owns its client: close it, preferably with try-with-resources, when it is no longer needed.
 * </p>
 * <pre>{@code
 * try (LibreTranslatePlugin plugin = new LibreTranslatePlugin("https://libretranslate.example.com", null)) {
 *     String translated = plugin.translateText("Bonjour", "en", "fr"); // "Hello"
 * }
 * }</pre>
 */
public class LibreTranslatePlugin implements AutoCloseable {

    /**
     * Maximum number of texts accepted by a batch translation.
     */
    public static final int MAX_BATCH_SIZE = 50;

    private final LibreTranslateClient client;
    private final LanguageRegistry languageRegistry;

    /**
     * Creates a plugin with the default configuration.
     *
     * @param apiUrl the instance base URL or translate endpoint
     * @param apiKey the API key, or {@code null} if the instance does not require one
     * @throws IllegalArgumentException if the URL is blank or invalid
     */
    public LibreTranslatePlugin(String apiUrl, String apiKey) {
        this(defaultConfig(apiUrl, apiKey));
    }

    /**
     * Creates a plugin with a custom configuration and the default languages.
     *
     * @param config the client configuration
     * @throws IllegalArgumentException if config is {@code null}
     */
    public LibreTranslatePlugin(LibreTranslateConfig config) {
        this(config, new LanguageRegistry());
    }

    /**
     * Creates a plugin with a custom configuration and language registry.
     *
     * @param config           the client configuration
     * @param languageRegistry the registry used to validate language codes, or {@code null} for the default one
     * @throws IllegalArgumentException if config is {@code null}
     */
    public LibreTranslatePlugin(LibreTranslateConfig config, LanguageRegistry languageRegistry) {
        this(new LibreTranslateClientImpl(config), languageRegistry);
    }

    /**
     * Creates a plugin on top of an existing client.
     *
     * @param client           the client used to call the API, closed together with the plugin
     * @param languageRegistry the registry used to validate language codes, or {@code null} for the default one
     */
    public LibreTranslatePlugin(LibreTranslateClient client, LanguageRegistry languageRegistry) {
        this.client = Objects.requireNonNull(client, "client");
        this.languageRegistry = languageRegistry != null ? languageRegistry : new LanguageRegistry();
    }

    private static LibreTranslateConfig defaultConfig(String apiUrl, String apiKey) {
        LibreTranslateConfigBuilder builder = LibreTranslateConfig.builder().apiUrl(apiUrl);
        if (apiKey != null && !apiKey.isBlank()) {
            builder.apiKey(apiKey);
        }
        return builder.build();
    }

    /**
     * Translates a text, letting the API detect its language.
     *
     * @param text       the text to translate
     * @param targetLang the target language code
     * @return the translated text
     * @throws LibreTranslateException  if the translation fails or the language is not supported
     * @throws IllegalArgumentException if the text or the target language is blank
     */
    public String translate(String text, String targetLang) throws LibreTranslateException {
        return translateText(text, targetLang, null);
    }

    /**
     * Translates a text, letting the API detect its language.
     *
     * @param text       the text to translate
     * @param targetLang the target language code
     * @return the translated text
     * @throws LibreTranslateException  if the translation fails or the language is not supported
     * @throws IllegalArgumentException if the text or the target language is blank
     */
    public String translateText(String text, String targetLang) throws LibreTranslateException {
        return translateText(text, targetLang, null);
    }

    /**
     * Translates a text.
     *
     * @param text       the text to translate
     * @param targetLang the target language code
     * @param sourceLang the source language code, or {@code null} to let the API detect it
     * @return the translated text
     * @throws LibreTranslateException  if the translation fails or a language is not supported
     * @throws IllegalArgumentException if the text or the target language is blank
     */
    public String translateText(String text, String targetLang, String sourceLang) throws LibreTranslateException {
        TranslationRequest request = buildRequest(singleText(text), targetLang, sourceLang);
        return translatedTexts(client.translate(request), request).getFirst();
    }

    /**
     * Translates several texts with a single API call.
     *
     * @param texts      the texts to translate, at most {@value #MAX_BATCH_SIZE}
     * @param targetLang the target language code
     * @param sourceLang the source language code, or {@code null} to let the API detect it
     * @return the translated texts, in the order of the given texts
     * @throws LibreTranslateException  if the translation fails or a language is not supported
     * @throws IllegalArgumentException if the texts or the target language are invalid
     */
    public List<String> translateBatch(List<String> texts, String targetLang, String sourceLang)
            throws LibreTranslateException {
        TranslationRequest request = buildRequest(batch(texts), targetLang, sourceLang);
        return translatedTexts(client.translate(request), request);
    }

    /**
     * Asynchronously translates a text, letting the API detect its language.
     *
     * @param text       the text to translate
     * @param targetLang the target language code
     * @return a future completed with the translated text, or exceptionally with a
     * {@link LibreTranslateException} as cause
     * @throws LibreTranslateException  if the language is not supported
     * @throws IllegalArgumentException if the text or the target language is blank
     */
    public CompletableFuture<String> translateTextAsync(String text, String targetLang) throws LibreTranslateException {
        return translateTextAsync(text, targetLang, null);
    }

    /**
     * Asynchronously translates a text.
     *
     * @param text       the text to translate
     * @param targetLang the target language code
     * @param sourceLang the source language code, or {@code null} to let the API detect it
     * @return a future completed with the translated text, or exceptionally with a
     * {@link LibreTranslateException} as cause
     * @throws LibreTranslateException  if a language is not supported
     * @throws IllegalArgumentException if the text or the target language is blank
     */
    public CompletableFuture<String> translateTextAsync(String text, String targetLang, String sourceLang)
            throws LibreTranslateException {
        return translateBatchAsync(singleText(text), targetLang, sourceLang).thenApply(List::getFirst);
    }

    /**
     * Asynchronously translates several texts with a single API call.
     *
     * @param texts      the texts to translate, at most {@value #MAX_BATCH_SIZE}
     * @param targetLang the target language code
     * @param sourceLang the source language code, or {@code null} to let the API detect it
     * @return a future completed with the translated texts, or exceptionally with a
     * {@link LibreTranslateException} as cause
     * @throws LibreTranslateException  if a language is not supported
     * @throws IllegalArgumentException if the texts or the target language are invalid
     */
    public CompletableFuture<List<String>> translateBatchAsync(List<String> texts, String targetLang, String sourceLang)
            throws LibreTranslateException {
        TranslationRequest request = buildRequest(batch(texts), targetLang, sourceLang);
        return client.translateAsync(request).thenApply(response -> {
            try {
                return translatedTexts(response, request);
            } catch (LibreTranslateException e) {
                throw new CompletionException(e);
            }
        });
    }

    /**
     * @return the underlying client
     */
    public LibreTranslateClient getClient() {
        return client;
    }

    /**
     * @return the registry used to validate language codes
     */
    public LanguageRegistry getLanguageRegistry() {
        return languageRegistry;
    }

    /**
     * @return the cached entries, or an empty list when caching is disabled
     */
    public List<TranslationCache.CacheEntry> getAllCache() {
        if (client instanceof LibreTranslateClientImpl impl) {
            return impl.getCache().map(TranslationCache::getAllCache).orElse(List.of());
        }
        return List.of();
    }

    /**
     * @return the client statistics, or {@code null} if the client does not expose any
     */
    public LibreTranslateClientImpl.MonitoringStats getMonitoringStats() {
        return client instanceof LibreTranslateClientImpl impl ? impl.getMonitoringStats() : null;
    }

    /**
     * Removes every cached translation. Does nothing when caching is disabled.
     */
    public void clearCache() {
        if (client instanceof LibreTranslateClientImpl impl) {
            impl.getCache().ifPresent(TranslationCache::clear);
        }
    }

    /**
     * Releases the resources of the underlying client. Equivalent to {@link #close()}.
     */
    public void shutdown() {
        close();
    }

    /**
     * Releases the resources of the underlying client.
     */
    @Override
    public void close() {
        client.close();
    }

    private static List<String> singleText(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Text to translate must not be null or empty");
        }
        return List.of(text);
    }

    private static List<String> batch(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            throw new IllegalArgumentException("Text batch to translate must not be null or empty");
        }
        if (texts.size() > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException("Batch size exceeds maximum of " + MAX_BATCH_SIZE);
        }
        return texts;
    }

    private TranslationRequest buildRequest(List<String> texts, String targetLang, String sourceLang)
            throws LibreTranslateException {
        if (targetLang == null || targetLang.isBlank()) {
            throw new IllegalArgumentException("Target language must not be null or empty");
        }
        return new TranslationRequestBuilder()
                .addTexts(texts)
                .setTargetLang(resolveTargetLanguage(targetLang))
                .setSourceLang(resolveSourceLanguage(sourceLang))
                .build();
    }

    private String resolveTargetLanguage(String targetLang) throws LibreTranslateException {
        return languageRegistry.resolve(targetLang)
                .filter(code -> !Language.AUTO.getCode().equals(code))
                .orElseThrow(() -> new LibreTranslateException("Unsupported target language: " + targetLang));
    }

    private String resolveSourceLanguage(String sourceLang) throws LibreTranslateException {
        if (sourceLang == null || sourceLang.isBlank()) {
            return Language.AUTO.getCode();
        }
        return languageRegistry.resolve(sourceLang)
                .orElseThrow(() -> new LibreTranslateException("Unsupported source language: " + sourceLang));
    }

    private static List<String> translatedTexts(TranslationResponse response, TranslationRequest request)
            throws LibreTranslateException {
        List<Translation> translations = response.translations();
        if (translations.size() != request.texts().size()) {
            throw new LibreTranslateException("Invalid translation count: expected %d, got %d"
                    .formatted(request.texts().size(), translations.size()));
        }
        return translations.stream().map(Translation::text).toList();
    }
}
