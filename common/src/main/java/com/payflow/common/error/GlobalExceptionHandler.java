package com.payflow.common.error;

import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;

import static com.payflow.common.tracing.CorrelationIdFilter.MDC_KEY;

/**
 * Shared across every service (each {@code @SpringBootApplication} scans {@code com.payflow.*}),
 * so a client always gets the same {@link ApiError} shape regardless of which service answered.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(PayflowException.class)
    public ResponseEntity<ApiError> handlePayflowException(PayflowException ex) {
        return build(ex.getStatus(), ex.getCode(), ex.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiError> handleIllegalArgument(IllegalArgumentException ex) {
        return build(HttpStatus.BAD_REQUEST, "BAD_REQUEST", ex.getMessage());
    }

    private ResponseEntity<ApiError> build(HttpStatus status, String code, String message) {
        ApiError body = new ApiError(Instant.now(), status.value(), code, message, MDC.get(MDC_KEY));
        return ResponseEntity.status(status).body(body);
    }
}
