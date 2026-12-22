package com.payflow.payment.stripe;

/** Port the service layer codes against; {@link SimulatedStripeGatewayClient} and {@link RealStripeGatewayClient} are the two adapters. */
public interface StripeGatewayClient {

    GatewayChargeResult charge(GatewayChargeRequest request) throws CardDeclinedException, PaymentGatewayException;
}
