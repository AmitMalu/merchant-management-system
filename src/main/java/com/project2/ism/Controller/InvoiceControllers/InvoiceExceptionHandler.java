package com.project2.ism.Controller.InvoiceControllers;

import com.project2.ism.DTO.Invoice.InvoiceDtos.ApiError;
import com.project2.ism.Exception.InvoiceApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;

/** Turns invoice errors into a response with the right HTTP status, only for the Invoice controllers. */
@RestControllerAdvice(assignableTypes = {AdminInvoiceController.class, MyInvoiceController.class,
        AdminTaxController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class InvoiceExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(InvoiceExceptionHandler.class);

    @ExceptionHandler(InvoiceApiException.class)
    public ResponseEntity<ApiError> handle(InvoiceApiException ex) {
        log.warn("Invoice API error {}: {}", ex.getStatus().value(), ex.getMessage());
        return ResponseEntity.status(ex.getStatus())
                .body(new ApiError(ex.getStatus().value(), ex.getMessage(), ex.getFieldMessages()));
    }

    /** Two people doing the same thing at the same moment: the database keeps only one. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> duplicate(DataIntegrityViolationException ex) {
        log.warn("Invoice API: duplicate refused: {}", ex.getMostSpecificCause().getMessage());
        return ResponseEntity.status(409)
                .body(new ApiError(409, "Someone else did this at the same time. Refresh and try again.", List.of()));
    }
}
