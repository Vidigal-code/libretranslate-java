package com.java.vidigal.code.test.request;

import com.java.vidigal.code.request.TranslationRequest;
import com.java.vidigal.code.request.TranslationResponse;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TranslationRequestTest {

    @Test
    void isNotAffectedByLaterChangesToTheGivenList() {
        List<String> texts = new ArrayList<>(List.of("Hello"));
        TranslationRequest request = new TranslationRequest(texts, "es", "en");

        texts.add("World");

        assertEquals(List.of("Hello"), request.texts());
    }

    @Test
    void treatsAMissingSourceLanguageAsAutomaticDetection() {
        assertEquals("auto", new TranslationRequest(List.of("Hello"), "es", null).sourceLang());
        assertEquals("auto", new TranslationRequest(List.of("Hello"), "es", " ").sourceLang());
    }

    @Test
    void rejectsInvalidArguments() {
        List<String> hello = List.of("Hello");
        List<String> withNull = Arrays.asList("Hello", null);

        assertThrows(IllegalArgumentException.class, () -> new TranslationRequest(null, "es", "en"));
        assertThrows(IllegalArgumentException.class, () -> new TranslationRequest(List.of(), "es", "en"));
        assertThrows(IllegalArgumentException.class, () -> new TranslationRequest(withNull, "es", "en"));
        assertThrows(IllegalArgumentException.class, () -> new TranslationRequest(hello, null, "en"));
        assertThrows(IllegalArgumentException.class, () -> new TranslationRequest(hello, " ", "en"));
    }

    @Test
    void aResponseWithoutTranslationsIsEmpty() {
        assertTrue(new TranslationResponse(null).translations().isEmpty());
    }
}
