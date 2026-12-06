package com.java.vidigal.code.language;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.vidigal.code.utilities.config.ApiEndpoints;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A thread-safe registry of the language codes accepted for translation.
 * <p>
 * It starts with the languages of {@link Language} and can be completed with the languages a
 * LibreTranslate instance really serves through {@link #fetchFromApi(String)}. Lookups ignore
 * case, while {@link #resolve(String)} returns the exact code expected by the API
 * (e.g. {@code "pt-br"} resolves to {@code "pt-BR"}).
 * </p>
 */
public class LanguageRegistry {

    private static final Logger logger = LoggerFactory.getLogger(LanguageRegistry.class);
    private static final int HTTP_OK = 200;
    private static final Duration FETCH_TIMEOUT = Duration.ofSeconds(10);
    private static final String CODE_FIELD = "code";

    /**
     * Canonical language codes indexed by their lower case form.
     */
    private final Map<String, String> codes = new ConcurrentHashMap<>();
    private final AtomicBoolean fetchedFromApi = new AtomicBoolean();
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    /**
     * Creates a registry with the default languages.
     */
    public LanguageRegistry() {
        this(HttpClient.newHttpClient(), new ObjectMapper());
    }

    /**
     * Creates a registry with the default languages and the given collaborators.
     *
     * @param httpClient   the HTTP client used by {@link #fetchFromApi(String)}
     * @param objectMapper the JSON mapper used to read the API response
     */
    public LanguageRegistry(HttpClient httpClient, ObjectMapper objectMapper) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        resetToDefaults();
    }

    /**
     * @param httpClient the HTTP client used by {@link #fetchFromApi(String)}
     * @return a registry using the given HTTP client
     */
    public static LanguageRegistry withHttpClient(HttpClient httpClient) {
        return new LanguageRegistry(httpClient, new ObjectMapper());
    }

    /**
     * @param objectMapper the JSON mapper used to read the API response
     * @return a registry using the given JSON mapper
     */
    public static LanguageRegistry withObjectMapper(ObjectMapper objectMapper) {
        return new LanguageRegistry(HttpClient.newHttpClient(), objectMapper);
    }

    /**
     * Adds the languages served by a LibreTranslate instance, read from its {@code /languages} endpoint.
     * <p>
     * A successful fetch is not repeated until {@link #resetApiFetchFlag()} or
     * {@link #resetToDefaults()} is called.
     * </p>
     *
     * @param apiUrl the instance base URL or translate endpoint
     * @return a future completed with {@code true} if the languages are loaded, {@code false} if the fetch failed
     * @throws IllegalArgumentException if the URL is blank or not a valid HTTP(S) URL
     */
    public CompletableFuture<Boolean> fetchFromApi(String apiUrl) {
        HttpRequest request = HttpRequest.newBuilder(ApiEndpoints.languages(apiUrl))
                .header("Accept", "application/json")
                .timeout(FETCH_TIMEOUT)
                .GET()
                .build();

        if (fetchedFromApi.getAndSet(true)) {
            return CompletableFuture.completedFuture(true);
        }
        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(this::registerFetchedLanguages)
                .exceptionally(failure -> {
                    logger.warn("Failed to fetch languages from {}", request.uri(), failure);
                    return false;
                })
                .whenComplete((loaded, failure) -> fetchedFromApi.set(Boolean.TRUE.equals(loaded)));
    }

    private boolean registerFetchedLanguages(HttpResponse<String> response) {
        if (response.statusCode() != HTTP_OK) {
            logger.warn("Failed to fetch languages, status: {}", response.statusCode());
            return false;
        }
        List<String> fetched = new ArrayList<>();
        try {
            for (JsonNode language : objectMapper.readTree(response.body())) {
                JsonNode code = language.path(CODE_FIELD);
                if (code.isTextual() && !code.asText().isBlank()) {
                    fetched.add(code.asText());
                }
            }
        } catch (JsonProcessingException e) {
            logger.warn("Failed to parse the languages returned by the API", e);
            return false;
        }
        fetched.forEach(code -> codes.put(key(code), code));
        logger.info("Fetched {} languages from the API", fetched.size());
        return true;
    }

    /**
     * @param code the language code, in any case
     * @return {@code true} if the language is supported
     */
    public boolean isSupported(String code) {
        return resolve(code).isPresent();
    }

    /**
     * Finds the exact code expected by the API for a language code given in any case.
     *
     * @param code the language code, in any case
     * @return the canonical code, or empty if the language is not supported
     */
    public Optional<String> resolve(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(codes.get(key(code)));
    }

    /**
     * Adds a language code. Null and blank codes are ignored.
     *
     * @param code the language code exactly as expected by the API
     */
    public void addLanguage(String code) {
        if (code != null && !code.isBlank()) {
            codes.putIfAbsent(key(code), code.strip());
        }
    }

    /**
     * Removes a language code. Null and blank codes are ignored.
     *
     * @param code the language code, in any case
     */
    public void removeLanguage(String code) {
        if (code != null && !code.isBlank()) {
            codes.remove(key(code));
        }
    }

    /**
     * Restores the default languages of {@link Language} and allows a new API fetch.
     */
    public final void resetToDefaults() {
        codes.clear();
        for (Language language : Language.values()) {
            codes.put(key(language.getCode()), language.getCode());
        }
        fetchedFromApi.set(false);
    }

    /**
     * @return an immutable snapshot of the supported language codes
     */
    public Set<String> getAllSupportedLanguages() {
        return Set.copyOf(codes.values());
    }

    /**
     * @return the number of supported languages
     */
    public int getSupportedLanguageCount() {
        return codes.size();
    }

    /**
     * @return {@code true} if the languages were fetched from the API, or a fetch is in progress
     */
    public boolean hasFetchedFromApi() {
        return fetchedFromApi.get();
    }

    /**
     * Allows {@link #fetchFromApi(String)} to query the API again.
     */
    public void resetApiFetchFlag() {
        fetchedFromApi.set(false);
    }

    private static String key(String code) {
        return code.strip().toLowerCase(Locale.ROOT);
    }
}
