package com.payflow.common.error;

import org.springframework.http.HttpStatus;

public class NotFoundException extends PayflowException {

    public NotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
    }
}
