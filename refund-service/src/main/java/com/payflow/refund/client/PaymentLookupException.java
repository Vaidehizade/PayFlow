package com.payflow.refund.client;

import com.payflow.common.error.PayflowException;
import org.springframework.http.HttpStatus;

public class PaymentLookupException extends PayflowException {

    public PaymentLookupException(String message) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_LOOKUP_FAILED", message);
    }
}
