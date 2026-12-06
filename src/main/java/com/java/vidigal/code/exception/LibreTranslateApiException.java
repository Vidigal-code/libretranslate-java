package com.java.vidigal.code.exception;

/**
 * Raised when the LibreTranslate API answers with an error status or a payload that cannot be understood.
 */
public class LibreTranslateApiException extends LibreTranslateException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    private final int statusCode;

    /**
     * @param message    the detail message
     * @param statusCode the HTTP status code returned by the API
     */
    public LibreTranslateApiException(String message, int statusCode) {
        super(message);
        this.statusCode = statusCode;
    }

    /**
     * @param message    the detail message
     * @param statusCode the HTTP status code returned by the API
     * @param cause      the underlying cause
     */
    public LibreTranslateApiException(String message, int statusCode, Throwable cause) {
        super(message, cause);
        this.statusCode = statusCode;
    }

    /**
     * @return the HTTP status code returned by the API
     */
    public int getStatusCode() {
        return statusCode;
    }
}
