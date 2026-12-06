package com.java.vidigal.code.request;

import java.util.List;

/**
 * The translations returned for a {@link TranslationRequest}, in the order of the requested texts.
 *
 * @param translations the translations, never {@code null}
 */
public record TranslationResponse(List<Translation> translations) {

    /**
     * Stores an immutable copy of the translations.
     */
    public TranslationResponse {
        translations = translations == null ? List.of() : List.copyOf(translations);
    }
}
