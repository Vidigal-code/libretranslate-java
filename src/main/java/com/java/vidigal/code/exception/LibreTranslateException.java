package com.java.vidigal.code.exception;

/**
 * Base checked exception for every failure reported by the LibreTranslate client,
 * such as network errors, interruptions, unsupported languages or API errors.
 */
public class LibreTranslateException extends Exception {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /**
     * @param message the detail message
     */
    public LibreTranslateException(String message) {
        super(message);
    }

    /**
     * @param message the detail message
     * @param cause   the underlying cause
     */
    public LibreTranslateException(String message, Throwable cause) {
        super(message, cause);
    }
}
