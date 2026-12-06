package com.java.vidigal.code.client;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.vidigal.code.exception.LibreTranslateApiException;
import com.java.vidigal.code.request.Translation;
import com.java.vidigal.code.request.TranslationRequest;
import com.java.vidigal.code.request.TranslationResponse;
import com.java.vidigal.code.utilities.config.LibreTranslateConfig;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Speaks the HTTP and JSON protocol of the LibreTranslate {@code /translate} endpoint.
 */
final class TranslateApiGateway {

    private static final int HTTP_OK = 200;
    private static final int MAX_ERROR_BODY_LENGTH = 500;
    private static final String JSON_MEDIA_TYPE = "application/json";
    private static final String USER_AGENT = "libretranslate-java";
    private static final String TEXT_FORMAT = "text";
    private static final String TRANSLATED_TEXT_FIELD = "translatedText";
    private static final String DETECTED_LANGUAGE_FIELD = "detectedLanguage";
    private static final String LANGUAGE_FIELD = "language";
    private static final String ERROR_FIELD = "error";

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    TranslateApiGateway(HttpClient httpClient, ObjectMapper objectMapper) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
    }

    /**
     * Sends a single translate call.
     *
     * @throws LibreTranslateApiException if the API answers with an error or an unexpected payload
     * @throws IOException                if the request cannot be sent or times out
     * @throws InterruptedException       if the calling thread is interrupted
     */
    TranslationResponse translate(TranslationRequest request, LibreTranslateConfig config)
            throws LibreTranslateApiException, IOException, InterruptedException {
        TranslatePayload payload = new TranslatePayload(
                request.texts(), request.sourceLang(), request.targetLang(), TEXT_FORMAT, config.getApiKey());

        HttpRequest httpRequest = HttpRequest.newBuilder(config.getTranslateUri())
                .header("Content-Type", JSON_MEDIA_TYPE)
                .header("Accept", JSON_MEDIA_TYPE)
                .header("User-Agent", USER_AGENT)
                .timeout(Duration.ofMillis(config.getSocketTimeout()))
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != HTTP_OK) {
            throw new LibreTranslateApiException(
                    "LibreTranslate API request failed with status %d: %s"
                            .formatted(response.statusCode(), errorMessage(response.body())),
                    response.statusCode());
        }
        return parseResponse(response.body(), request.texts().size());
    }

    private TranslationResponse parseResponse(String body, int expectedCount) throws LibreTranslateApiException {
        JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (JsonProcessingException e) {
            throw new LibreTranslateApiException("LibreTranslate API returned malformed JSON", HTTP_OK, e);
        }
        JsonNode translatedText = root.path(TRANSLATED_TEXT_FIELD);
        List<String> texts = new ArrayList<>();
        if (translatedText.isArray()) {
            translatedText.forEach(node -> texts.add(node.asText()));
        } else if (translatedText.isTextual()) {
            texts.add(translatedText.asText());
        }
        if (texts.size() != expectedCount) {
            throw new LibreTranslateApiException(
                    "LibreTranslate API returned %d translations for %d texts".formatted(texts.size(), expectedCount),
                    HTTP_OK);
        }
        JsonNode detectedLanguage = root.path(DETECTED_LANGUAGE_FIELD);
        List<Translation> translations = new ArrayList<>(texts.size());
        for (int index = 0; index < texts.size(); index++) {
            translations.add(new Translation(texts.get(index), detectedLanguageAt(detectedLanguage, index)));
        }
        return new TranslationResponse(translations);
    }

    /**
     * The API reports the detected language as one object, or as one object per text for batches.
     */
    private static String detectedLanguageAt(JsonNode detectedLanguage, int index) {
        JsonNode detection = detectedLanguage.isArray() ? detectedLanguage.path(index) : detectedLanguage;
        JsonNode language = detection.path(LANGUAGE_FIELD);
        return language.isTextual() ? language.asText() : null;
    }

    private String errorMessage(String body) {
        if (body == null || body.isBlank()) {
            return "no response body";
        }
        try {
            JsonNode error = objectMapper.readTree(body).path(ERROR_FIELD);
            if (error.isTextual()) {
                return error.asText();
            }
        } catch (JsonProcessingException e) {
            // Not JSON (e.g. an HTML page from a proxy): fall back to the raw body below.
        }
        return body.length() <= MAX_ERROR_BODY_LENGTH ? body : body.substring(0, MAX_ERROR_BODY_LENGTH) + "...";
    }

    /**
     * JSON body of the {@code /translate} endpoint.
     */
    private record TranslatePayload(
            List<String> q,
            String source,
            String target,
            String format,
            @JsonProperty("api_key") @JsonInclude(JsonInclude.Include.NON_NULL) String apiKey) {
    }
}
