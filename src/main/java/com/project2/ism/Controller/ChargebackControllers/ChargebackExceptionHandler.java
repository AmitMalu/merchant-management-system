package com.project2.ism.Controller.ChargebackControllers;

import com.project2.ism.DTO.Chargeback.ChargebackDtos.ApiError;
import com.project2.ism.Exception.ChargebackApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.List;

/** Turns ChargebackApiException into a response with the right HTTP status, only for the Chargeback controllers. */
@RestControllerAdvice(assignableTypes = {AdminChargebackController.class, MerchantChargebackController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ChargebackExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ChargebackExceptionHandler.class);

    @ExceptionHandler(ChargebackApiException.class)
    public ResponseEntity<ApiError> handle(ChargebackApiException ex) {
        log.warn("Chargeback API error {}: {}", ex.getStatus().value(), ex.getMessage());
        return ResponseEntity.status(ex.getStatus())
                .body(new ApiError(ex.getStatus().value(), ex.getMessage(), ex.getFieldMessages()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiError> tooBig(MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(new ApiError(413, "The files are too large (20 MB at most in total).", List.of()));
    }
}
