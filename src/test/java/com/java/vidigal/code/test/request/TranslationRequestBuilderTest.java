package com.java.vidigal.code.test.request;

import com.java.vidigal.code.builder.TranslationRequestBuilder;
import com.java.vidigal.code.request.TranslationRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TranslationRequestBuilderTest {

    private final TranslationRequestBuilder builder = new TranslationRequestBuilder();

    @Test
    void buildsARequestWithEveryText() {
        TranslationRequest request = builder
                .addText("Hello")
                .addTexts(List.of("World", "!"))
                .setTargetLang("es")
                .setSourceLang("en")
                .build();

        assertEquals(new TranslationRequest(List.of("Hello", "World", "!"), "es", "en"), request);
    }

    @Test
    void defaultsToAutomaticLanguageDetection() {
        TranslationRequest request = builder.addText("Hello").setTargetLang("es").build();

        assertEquals("auto", request.sourceLang());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void rejectsABlankText(String text) {
        assertThrows(IllegalArgumentException.class, () -> builder.addText(text));
    }

    @Test
    void acceptsATextOfTheMaximumLengthOnly() {
        String longest = "a".repeat(TranslationRequestBuilder.MAX_TEXT_LENGTH);

        builder.addText(longest);

        assertThrows(IllegalArgumentException.class, () -> builder.addText(longest + "a"));
    }

    @Test
    void rejectsANullListOfTexts() {
        assertThrows(IllegalArgumentException.class, () -> builder.addTexts(null));
    }

    @Test
    void requiresAtLeastOneText() {
        builder.setTargetLang("es");

        assertThrows(IllegalStateException.class, builder::build);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void requiresATargetLanguage(String targetLang) {
        builder.addText("Hello").setTargetLang(targetLang);

        assertThrows(IllegalStateException.class, builder::build);
    }
}
