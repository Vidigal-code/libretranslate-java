package com.java.vidigal.code.test.language;

import com.java.vidigal.code.language.Language;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LanguageTest {

    @ParameterizedTest
    @CsvSource({
            "en, ENGLISH",
            "EN, ENGLISH",
            "sq, ALBANIAN",
            "pt-BR, PORTUGUESE_BRAZIL",
            "pt-br, PORTUGUESE_BRAZIL",
            "ZH-HANT, CHINESE_TRADITIONAL",
            "auto, AUTO"
    })
    void findsALanguageByItsCodeIgnoringCase(String code, Language expected) {
        assertEquals(Optional.of(expected), Language.fromCode(code));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "xx", "english"})
    void findsNothingForAnUnknownCode(String code) {
        assertTrue(Language.fromCode(code).isEmpty());
    }

    @ParameterizedTest
    @EnumSource(Language.class)
    void everyLanguageRoundTripsThroughItsCode(Language language) {
        assertEquals(language.getCode(), language.toString());
        assertEquals(Optional.of(language), Language.fromCode(language.getCode().toUpperCase(Locale.ROOT)));
    }

    @Test
    void codesAreUnique() {
        long distinctCodes = Arrays.stream(Language.values()).map(Language::getCode).distinct().count();

        assertEquals(Language.values().length, distinctCodes);
    }
}
