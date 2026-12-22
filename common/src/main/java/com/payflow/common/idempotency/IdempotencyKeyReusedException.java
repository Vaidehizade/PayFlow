package com.payflow.common.idempotency;

import com.payflow.common.error.PayflowException;
import org.springframework.http.HttpStatus;

/** Same Idempotency-Key was sent with a different request body than the first time it was used. */
public class IdempotencyKeyReusedException extends PayflowException {

    public IdempotencyKeyReusedException(String idempotencyKey) {
        super(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                "Idempotency-Key '%s' was already used with a different request body".formatted(idempotencyKey));
    }
}
