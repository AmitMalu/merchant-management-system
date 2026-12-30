package com.project2.ism.Exception;

import org.springframework.http.HttpStatus;

import java.util.List;

/** An error of the Invoice APIs that carries its own HTTP status. */
public class InvoiceApiException extends RuntimeException {

    private final HttpStatus status;
    private final List<String> fieldMessages;

    private InvoiceApiException(HttpStatus status, String message, List<String> fieldMessages) {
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

    public static InvoiceApiException unauthorized(String message) {
        return new InvoiceApiException(HttpStatus.UNAUTHORIZED, message, List.of());
    }

    public static InvoiceApiException forbidden(String message) {
        return new InvoiceApiException(HttpStatus.FORBIDDEN, message, List.of());
    }

    public static InvoiceApiException notFound(String message) {
        return new InvoiceApiException(HttpStatus.NOT_FOUND, message, List.of());
    }

    public static InvoiceApiException badRequest(String message) {
        return new InvoiceApiException(HttpStatus.BAD_REQUEST, message, List.of());
    }

    public static InvoiceApiException conflict(String message) {
        return new InvoiceApiException(HttpStatus.CONFLICT, message, List.of());
    }

    public static InvoiceApiException validation(List<String> fieldMessages) {
        return new InvoiceApiException(HttpStatus.BAD_REQUEST, fieldMessages.get(0), fieldMessages);
    }
}
