package com.java.vidigal.code.client;

import com.java.vidigal.code.exception.LibreTranslateException;
import com.java.vidigal.code.request.TranslationRequest;
import com.java.vidigal.code.request.TranslationResponse;

import java.util.concurrent.CompletableFuture;

/**
 * Client of the LibreTranslate translation API.
 * <pre>{@code
 * try (LibreTranslateClient client = new LibreTranslateClientImpl(config)) {
 *     TranslationRequest request = new TranslationRequest(List.of("Hello"), "es", "en");
 *     String translated = client.translate(request).translations().getFirst().text();
 * }
 * }</pre>
 */
public interface LibreTranslateClient extends AutoCloseable {

    /**
     * Translates the texts of a request, blocking until the API answers.
     *
     * @param request the translation request, must not be {@code null}
     * @return the translations, one per requested text and in the same order
     * @throws LibreTranslateException  if the translation fails
     * @throws IllegalArgumentException if the request is {@code null}
     * @throws IllegalStateException    if the client is closed
     */
    TranslationResponse translate(TranslationRequest request) throws LibreTranslateException;

    /**
     * Translates the texts of a request without blocking the caller.
     *
     * @param request the translation request, must not be {@code null}
     * @return a future completed with the translations, or completed exceptionally with a
     * {@link LibreTranslateException} as cause if the translation fails
     * @throws IllegalArgumentException if the request is {@code null}
     * @throws IllegalStateException    if the client is closed
     */
    CompletableFuture<TranslationResponse> translateAsync(TranslationRequest request);

    /**
     * Releases every resource held by the client. Calling it more than once has no effect.
     */
    @Override
    void close();
}
