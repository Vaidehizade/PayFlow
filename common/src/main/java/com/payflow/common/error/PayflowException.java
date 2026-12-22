package com.payflow.common.error;

import org.springframework.http.HttpStatus;

/** Base type for exceptions that should surface as a structured {@link ApiError} instead of a 500. */
public class PayflowException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public PayflowException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
