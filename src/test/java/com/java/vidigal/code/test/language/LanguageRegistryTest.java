package com.java.vidigal.code.test.language;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.vidigal.code.language.Language;
import com.java.vidigal.code.language.LanguageRegistry;
import com.java.vidigal.code.test.support.StubLibreTranslateServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;

import java.net.http.HttpClient;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LanguageRegistryTest {

    private static final String LANGUAGES = """
            [{"code":"en","name":"English","targets":["xx"]},
             {"code":"xx-Latn","name":"Example","targets":["en"]},
             {"code":" ","name":"Blank"},
             {"name":"No code"}]
            """;

    private final StubLibreTranslateServer server = new StubLibreTranslateServer();
    private final LanguageRegistry registry = new LanguageRegistry();

    @AfterEach
    void stopServer() {
        server.close();
    }

    @Test
    void startsWithTheDefaultLanguages() {
        assertEquals(Language.values().length, registry.getSupportedLanguageCount());
        assertTrue(registry.getAllSupportedLanguages().containsAll(Set.of("en", "pt-BR", "zh-Hant", "auto")));
        assertFalse(registry.hasFetchedFromApi());
    }

    @Test
    void resolvesCodesIgnoringCase() {
        assertTrue(registry.isSupported("EN"));
        assertEquals(Optional.of("pt-BR"), registry.resolve(" PT-br "));
        assertEquals(Optional.empty(), registry.resolve("xx"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    void ignoresBlankCodes(String code) {
        registry.addLanguage(code);
        registry.removeLanguage(code);

        assertFalse(registry.isSupported(code));
        assertEquals(Language.values().length, registry.getSupportedLanguageCount());
    }

    @Test
    void addsAndRemovesCustomLanguages() {
        registry.addLanguage("xx-Latn");
        assertEquals(Optional.of("xx-Latn"), registry.resolve("XX-LATN"));

        registry.removeLanguage("XX-latn");
        assertFalse(registry.isSupported("xx-Latn"));
    }

    @Test
    void addingAKnownLanguageKeepsItsCanonicalCode() {
        registry.addLanguage("PT-BR");

        assertEquals(Optional.of("pt-BR"), registry.resolve("pt-br"));
    }

    @Test
    void restoresTheDefaults() {
        registry.addLanguage("xx");
        registry.removeLanguage("en");

        registry.resetToDefaults();

        assertTrue(registry.isSupported("en"));
        assertFalse(registry.isSupported("xx"));
    }

    @Test
    void returnsAnImmutableSnapshotOfTheLanguages() {
        Set<String> languages = registry.getAllSupportedLanguages();

        assertThrows(UnsupportedOperationException.class, () -> languages.add("xx"));
    }

    @Test
    void addsTheLanguagesServedByTheApi() {
        server.setLanguagesResponse(200, LANGUAGES);

        assertTrue(registry.fetchFromApi(server.baseUrl() + "/translate").join());

        assertEquals(Optional.of("xx-Latn"), registry.resolve("xx-latn"));
        assertEquals(Language.values().length + 1, registry.getSupportedLanguageCount());
        assertTrue(registry.hasFetchedFromApi());
    }

    @Test
    void fetchesOnlyOnceUntilTheFlagIsReset() {
        server.setLanguagesResponse(200, LANGUAGES);

        registry.fetchFromApi(server.baseUrl()).join();
        assertTrue(registry.fetchFromApi(server.baseUrl()).join());
        assertEquals(1, server.languagesRequestCount());

        registry.resetApiFetchFlag();
        registry.fetchFromApi(server.baseUrl()).join();
        assertEquals(2, server.languagesRequestCount());
    }

    @Test
    void allowsANewFetchAfterAnErrorStatus() {
        server.setLanguagesResponse(500, "{\"error\":\"boom\"}");

        assertFalse(registry.fetchFromApi(server.baseUrl()).join());
        assertFalse(registry.hasFetchedFromApi());

        server.setLanguagesResponse(200, LANGUAGES);
        assertTrue(registry.fetchFromApi(server.baseUrl()).join());
    }

    @Test
    void reportsAnUnreadableResponseAsAFailedFetch() {
        server.setLanguagesResponse(200, "not json");

        assertFalse(registry.fetchFromApi(server.baseUrl()).join());
        assertFalse(registry.hasFetchedFromApi());
    }

    @Test
    void reportsAnUnreachableApiAsAFailedFetch() {
        server.close();

        assertFalse(registry.fetchFromApi(server.baseUrl()).join());
        assertFalse(registry.hasFetchedFromApi());
    }

    @ParameterizedTest
    @NullAndEmptySource
    void rejectsABlankApiUrl(String apiUrl) {
        assertThrows(IllegalArgumentException.class, () -> registry.fetchFromApi(apiUrl));
    }

    @Test
    void canBeCreatedWithCustomCollaborators() {
        assertTrue(LanguageRegistry.withHttpClient(HttpClient.newHttpClient()).isSupported("en"));
        assertTrue(LanguageRegistry.withObjectMapper(new ObjectMapper()).isSupported("en"));
    }
}
