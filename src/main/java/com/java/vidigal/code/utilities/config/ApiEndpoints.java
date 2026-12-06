package com.java.vidigal.code.utilities.config;

import java.net.URI;
import java.util.List;
import java.util.Locale;

/**
 * Resolves the LibreTranslate endpoints from a user supplied API URL.
 * <p>
 * Both the instance base URL ({@code https://host}) and the translate endpoint
 * ({@code https://host/translate}) are accepted.
 * </p>
 */
public final class ApiEndpoints {

    private static final String TRANSLATE_PATH = "/translate";
    private static final String LANGUAGES_PATH = "/languages";
    private static final List<String> KNOWN_PATHS = List.of(TRANSLATE_PATH, LANGUAGES_PATH);
    private static final List<String> SUPPORTED_SCHEMES = List.of("http", "https");

    private ApiEndpoints() {
    }

    /**
     * @param apiUrl the instance base URL or translate endpoint
     * @return the URI of the {@code /translate} endpoint
     * @throws IllegalArgumentException if the URL is blank or not a valid HTTP(S) URL
     */
    public static URI translate(String apiUrl) {
        return URI.create(baseUrl(apiUrl) + TRANSLATE_PATH);
    }

    /**
     * @param apiUrl the instance base URL or translate endpoint
     * @return the URI of the {@code /languages} endpoint
     * @throws IllegalArgumentException if the URL is blank or not a valid HTTP(S) URL
     */
    public static URI languages(String apiUrl) {
        return URI.create(baseUrl(apiUrl) + LANGUAGES_PATH);
    }

    private static String baseUrl(String apiUrl) {
        if (apiUrl == null || apiUrl.isBlank()) {
            throw new IllegalArgumentException("API URL cannot be null or blank");
        }
        String base = stripTrailingSlashes(apiUrl.strip());
        for (String path : KNOWN_PATHS) {
            if (base.endsWith(path)) {
                base = stripTrailingSlashes(base.substring(0, base.length() - path.length()));
                break;
            }
        }
        requireHttpUrl(base, apiUrl);
        return base;
    }

    private static void requireHttpUrl(String base, String original) {
        URI uri;
        try {
            uri = URI.create(base);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("API URL is not a valid URL: " + original, e);
        }
        String scheme = uri.getScheme();
        if (scheme == null || !SUPPORTED_SCHEMES.contains(scheme.toLowerCase(Locale.ROOT)) || uri.getHost() == null) {
            throw new IllegalArgumentException("API URL must be an absolute http or https URL: " + original);
        }
    }

    private static String stripTrailingSlashes(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '/') {
            end--;
        }
        return value.substring(0, end);
    }
}
