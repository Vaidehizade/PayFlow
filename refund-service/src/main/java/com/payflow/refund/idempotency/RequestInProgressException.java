package com.payflow.refund.idempotency;

import com.payflow.common.error.PayflowException;
import org.springframework.http.HttpStatus;

public class RequestInProgressException extends PayflowException {

    public RequestInProgressException(String idempotencyKey) {
        super(HttpStatus.CONFLICT, "REQUEST_IN_PROGRESS",
                "A request with Idempotency-Key '%s' is already being processed".formatted(idempotencyKey));
    }
}
