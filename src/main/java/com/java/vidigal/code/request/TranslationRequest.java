package com.java.vidigal.code.request;

import com.java.vidigal.code.language.Language;

import java.util.List;
import java.util.Objects;

/**
 * An immutable request to translate one or more texts.
 * <p>
 * Requests are value objects: two requests with the same texts and languages are equal, which
 * makes them safe to use as cache keys.
 * </p>
 *
 * @param texts      the texts to translate, at least one
 * @param targetLang the target language code as expected by the API (e.g. {@code "es"}, {@code "pt-BR"})
 * @param sourceLang the source language code, or {@code "auto"} for automatic detection
 */
public record TranslationRequest(List<String> texts, String targetLang, String sourceLang) {

    /**
     * Validates the request and normalizes a missing source language to {@code "auto"}.
     *
     * @throws IllegalArgumentException if no text is given, a text is {@code null} or the target language is blank
     */
    public TranslationRequest {
        if (texts == null || texts.isEmpty()) {
            throw new IllegalArgumentException("At least one text is required");
        }
        if (texts.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Texts must not contain null elements");
        }
        if (targetLang == null || targetLang.isBlank()) {
            throw new IllegalArgumentException("Target language cannot be null or empty");
        }
        texts = List.copyOf(texts);
        sourceLang = sourceLang == null || sourceLang.isBlank() ? Language.AUTO.getCode() : sourceLang;
    }
}
