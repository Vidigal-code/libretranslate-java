package com.java.vidigal.code.request;

/**
 * A single translated text.
 *
 * @param text                   the translated text
 * @param detectedSourceLanguage the source language detected by the API, or {@code null} when the
 *                               source language was given explicitly
 */
public record Translation(String text, String detectedSourceLanguage) {
}
