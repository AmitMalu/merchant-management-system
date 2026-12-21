package com.project2.ism.Exception;

import org.springframework.http.HttpStatus;

import java.util.List;

/** An error of the Chargeback APIs that carries its own HTTP status. */
public class ChargebackApiException extends RuntimeException {

    private final HttpStatus status;
    private final List<String> fieldMessages;

    public ChargebackApiException(HttpStatus status, String message) {
        this(status, message, List.of());
    }

    public ChargebackApiException(HttpStatus status, String message, List<String> fieldMessages) {
        super(message);
        this.status = status;
        this.fieldMessages = fieldMessages;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public List<String> getFieldMessages() {
        return fieldMessages;
    }

    public static ChargebackApiException unauthorized(String message) {
        return new ChargebackApiException(HttpStatus.UNAUTHORIZED, message);
    }

    public static ChargebackApiException forbidden(String message) {
        return new ChargebackApiException(HttpStatus.FORBIDDEN, message);
    }

    public static ChargebackApiException notFound(String message) {
        return new ChargebackApiException(HttpStatus.NOT_FOUND, message);
    }

    public static ChargebackApiException badRequest(String message) {
        return new ChargebackApiException(HttpStatus.BAD_REQUEST, message);
    }

    /** The case is not in a state that allows this (for example: already resolved). */
    public static ChargebackApiException conflict(String message) {
        return new ChargebackApiException(HttpStatus.CONFLICT, message);
    }

    public static ChargebackApiException validation(List<String> fieldMessages) {
        return new ChargebackApiException(HttpStatus.BAD_REQUEST, fieldMessages.get(0), fieldMessages);
    }
}
