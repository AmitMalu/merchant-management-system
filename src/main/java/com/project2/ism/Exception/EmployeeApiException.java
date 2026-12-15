package com.project2.ism.Exception;

import org.springframework.http.HttpStatus;

import java.util.List;

/** An error of the Employee Management APIs that carries its own HTTP status (and optionally field messages). */
public class EmployeeApiException extends RuntimeException {

    private final HttpStatus status;
    private final List<String> fieldMessages;

    public EmployeeApiException(HttpStatus status, String message) {
        this(status, message, List.of());
    }

    public EmployeeApiException(HttpStatus status, String message, List<String> fieldMessages) {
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

    public static EmployeeApiException unauthorized(String message) {
        return new EmployeeApiException(HttpStatus.UNAUTHORIZED, message);
    }

    public static EmployeeApiException forbidden(String message) {
        return new EmployeeApiException(HttpStatus.FORBIDDEN, message);
    }

    public static EmployeeApiException notFound(String message) {
        return new EmployeeApiException(HttpStatus.NOT_FOUND, message);
    }

    public static EmployeeApiException badRequest(String message) {
        return new EmployeeApiException(HttpStatus.BAD_REQUEST, message);
    }

    /** One or more field errors; the message is the first one so a simple toast still reads well. */
    public static EmployeeApiException validation(List<String> fieldMessages) {
        return new EmployeeApiException(HttpStatus.BAD_REQUEST, fieldMessages.get(0), fieldMessages);
    }
}
