package com.project2.ism.Controller.EmployeeControllers;

import com.project2.ism.DTO.Employee.EmployeeDtos.ApiError;
import com.project2.ism.Exception.EmployeeApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns EmployeeApiException into a response with the right HTTP status, only for the Employee Management controllers. */
@RestControllerAdvice(assignableTypes = {EmployeeController.class, DepartmentController.class, ShiftController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class EmployeeExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(EmployeeExceptionHandler.class);

    @ExceptionHandler(EmployeeApiException.class)
    public ResponseEntity<ApiError> handle(EmployeeApiException ex) {
        log.warn("Employee API error {}: {}", ex.getStatus().value(), ex.getMessage());
        return ResponseEntity.status(ex.getStatus())
                .body(new ApiError(ex.getStatus().value(), ex.getMessage(), ex.getFieldMessages()));
    }
}
