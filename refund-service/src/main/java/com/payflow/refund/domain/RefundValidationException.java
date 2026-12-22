package com.payflow.refund.domain;

import com.payflow.common.error.PayflowException;
import org.springframework.http.HttpStatus;

/** The refund request itself is invalid against the (synchronously looked-up) state of the original payment — not a gateway outcome. */
public class RefundValidationException extends PayflowException {

    public RefundValidationException(String code, String message) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, code, message);
    }
}
