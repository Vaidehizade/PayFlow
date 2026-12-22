package com.payflow.refund.stripe;

public interface StripeRefundGatewayClient {

    GatewayRefundResult refund(GatewayRefundRequest request) throws RefundDeniedException, RefundGatewayException;
}
