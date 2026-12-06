package com.java.vidigal.code.language;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Languages served by the public LibreTranslate models, with the codes expected by the API.
 * <p>
 * A self-hosted instance may offer a different set; use
 * {@link LanguageRegistry#fetchFromApi(String)} to load the languages an instance really supports.
 * </p>
 */
public enum Language {
    ALBANIAN("sq"),
    ARABIC("ar"),
    AZERBAIJANI("az"),
    BASQUE("eu"),
    BENGALI("bn"),
    BULGARIAN("bg"),
    CATALAN("ca"),
    CHINESE("zh"),
    CHINESE_SIMPLIFIED("zh-Hans"),
    CHINESE_TRADITIONAL("zh-Hant"),
    CZECH("cs"),
    DANISH("da"),
    DUTCH("nl"),
    ENGLISH("en"),
    ESPERANTO("eo"),
    ESTONIAN("et"),
    FINNISH("fi"),
    FRENCH("fr"),
    GALICIAN("gl"),
    GERMAN("de"),
    GREEK("el"),
    HEBREW("he"),
    HINDI("hi"),
    HUNGARIAN("hu"),
    INDONESIAN("id"),
    IRISH("ga"),
    ITALIAN("it"),
    JAPANESE("ja"),
    KOREAN("ko"),
    KYRGYZ("ky"),
    LATVIAN("lv"),
    LITHUANIAN("lt"),
    MALAY("ms"),
    NORWEGIAN_BOKMAL("nb"),
    PERSIAN("fa"),
    POLISH("pl"),
    PORTUGUESE("pt"),
    PORTUGUESE_BRAZIL("pt-BR"),
    ROMANIAN("ro"),
    RUSSIAN("ru"),
    SERBIAN("sr"),
    SLOVAK("sk"),
    SLOVENIAN("sl"),
    SPANISH("es"),
    SWAHILI("sw"),
    SWEDISH("sv"),
    TAGALOG("tl"),
    THAI("th"),
    TURKISH("tr"),
    UKRAINIAN("uk"),
    URDU("ur"),
    VIETNAMESE("vi"),
    /**
     * Lets the API detect the source language. Only valid as a source language.
     */
    AUTO("auto");

    private static final Map<String, Language> BY_CODE = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(language -> language.code.toLowerCase(Locale.ROOT), Function.identity()));

    private final String code;

    Language(String code) {
        this.code = code;
    }

    /**
     * Finds a language by its code, ignoring case.
     *
     * @param code the language code (e.g. {@code "EN"}, {@code "pt-br"})
     * @return the matching language, or empty if the code is unknown, null or blank
     */
    public static Optional<Language> fromCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_CODE.get(code.toLowerCase(Locale.ROOT)));
    }

    /**
     * @return the language code as expected by the API
     */
    public String getCode() {
        return code;
    }

    @Override
    public String toString() {
        return code;
    }
}
