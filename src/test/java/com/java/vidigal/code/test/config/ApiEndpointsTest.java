package com.java.vidigal.code.test.config;

import com.java.vidigal.code.utilities.config.ApiEndpoints;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ApiEndpointsTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "https://host.example/api",
            "https://host.example/api/",
            "https://host.example/api/translate",
            "https://host.example/api/translate/",
            "https://host.example/api/languages",
            "  https://host.example/api  "
    })
    void resolvesTheEndpointsFromAnyAcceptedForm(String apiUrl) {
        assertEquals(URI.create("https://host.example/api/translate"), ApiEndpoints.translate(apiUrl));
        assertEquals(URI.create("https://host.example/api/languages"), ApiEndpoints.languages(apiUrl));
    }
}
