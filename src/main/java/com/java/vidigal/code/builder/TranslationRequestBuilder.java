package com.java.vidigal.code.builder;

import com.java.vidigal.code.request.TranslationRequest;

import java.util.ArrayList;
import java.util.List;

/**
 * Fluent builder for {@link TranslationRequest} objects.
 */
public class TranslationRequestBuilder {

    /**
     * Maximum number of characters accepted per text segment.
     */
    public static final int MAX_TEXT_LENGTH = 10_000;

    private final List<String> texts = new ArrayList<>();
    private String targetLang;
    private String sourceLang;

    /**
     * Adds a text segment to translate.
     *
     * @param text the text segment
     * @return this builder
     * @throws IllegalArgumentException if the text is null, blank or longer than {@value #MAX_TEXT_LENGTH} characters
     */
    public TranslationRequestBuilder addText(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Text cannot be null or empty");
        }
        if (text.length() > MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException("Text length exceeds maximum of " + MAX_TEXT_LENGTH + " characters");
        }
        texts.add(text);
        return this;
    }

    /**
     * Adds several text segments to translate.
     *
     * @param texts the text segments
     * @return this builder
     * @throws IllegalArgumentException if the list is null or any text is invalid
     */
    public TranslationRequestBuilder addTexts(List<String> texts) {
        if (texts == null) {
            throw new IllegalArgumentException("Texts cannot be null");
        }
        texts.forEach(this::addText);
        return this;
    }

    /**
     * @param targetLang the target language code (e.g. {@code "es"})
     * @return this builder
     */
    public TranslationRequestBuilder setTargetLang(String targetLang) {
        this.targetLang = targetLang;
        return this;
    }

    /**
     * @param sourceLang the source language code, or {@code null} for automatic detection
     * @return this builder
     */
    public TranslationRequestBuilder setSourceLang(String sourceLang) {
        this.sourceLang = sourceLang;
        return this;
    }

    /**
     * Builds the request.
     *
     * @return a new {@link TranslationRequest}
     * @throws IllegalStateException if no text was added or the target language is missing
     */
    public TranslationRequest build() {
        if (texts.isEmpty()) {
            throw new IllegalStateException("Text cannot be empty");
        }
        if (targetLang == null || targetLang.isBlank()) {
            throw new IllegalStateException("Target language cannot be null or empty");
        }
        return new TranslationRequest(texts, targetLang, sourceLang);
    }
}
