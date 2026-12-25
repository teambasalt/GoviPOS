package com.govipos.common.api;

import java.util.Objects;

/**
 * Typed runtime exception representing backend communication, timeout, HTTP, or JSON errors.
 */
public class ApiException extends RuntimeException {

    public enum ErrorType {
        CONNECTION_ERROR,
        TIMEOUT,
        HTTP_ERROR,
        SERIALIZATION_ERROR
    }

    private final ErrorType errorType;
    private final int statusCode;

    private ApiException(ErrorType errorType, int statusCode, String message, Throwable cause) {
        super(message, cause);
        this.errorType = Objects.requireNonNull(errorType, "errorType must not be null");
        this.statusCode = statusCode;
    }

    public static ApiException connectionError(String message, Throwable cause) {
        return new ApiException(ErrorType.CONNECTION_ERROR, -1, message, cause);
    }

    public static ApiException timeout(String message, Throwable cause) {
        return new ApiException(ErrorType.TIMEOUT, -1, message, cause);
    }

    public static ApiException httpError(int statusCode, String message) {
        return new ApiException(ErrorType.HTTP_ERROR, statusCode, message, null);
    }

    public static ApiException serializationError(String message, Throwable cause) {
        return new ApiException(ErrorType.SERIALIZATION_ERROR, -1, message, cause);
    }

    public ErrorType getErrorType() {
        return errorType;
    }

    /**
     * Returns the HTTP status code for {@link ErrorType#HTTP_ERROR}, or {@code -1} otherwise.
     */
    public int getStatusCode() {
        return statusCode;
    }
}
