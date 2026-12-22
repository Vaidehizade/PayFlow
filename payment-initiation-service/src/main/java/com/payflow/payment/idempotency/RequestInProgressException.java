package com.payflow.payment.idempotency;

import com.payflow.common.error.PayflowException;
import org.springframework.http.HttpStatus;

/** A request with this Idempotency-Key is currently being processed by another in-flight call. */
public class RequestInProgressException extends PayflowException {

    public RequestInProgressException(String idempotencyKey) {
        super(HttpStatus.CONFLICT, "REQUEST_IN_PROGRESS",
                "A request with Idempotency-Key '%s' is already being processed".formatted(idempotencyKey));
    }
}
