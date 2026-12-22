package com.payflow.refund.stripe;

import com.stripe.exception.ApiConnectionException;
import com.stripe.exception.ApiException;
import com.stripe.exception.InvalidRequestException;
import com.stripe.exception.StripeException;
import com.stripe.model.Refund;
import com.stripe.net.RequestOptions;
import com.stripe.param.RefundCreateParams;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Real Stripe test-mode refund. Opt in with payflow.stripe.mode=live (same guard rail as payment-initiation-service: the key must be sk_test_...). */
@Component
@ConditionalOnProperty(name = "payflow.stripe.mode", havingValue = "live")
public class RealStripeRefundGatewayClient implements StripeRefundGatewayClient {

    private static final Logger log = LoggerFactory.getLogger(RealStripeRefundGatewayClient.class);

    private final String secretKey;

    public RealStripeRefundGatewayClient(@Value("${payflow.stripe.secret-key}") String secretKey) {
        if (secretKey == null || !secretKey.startsWith("sk_test_")) {
            throw new IllegalStateException("payflow.stripe.secret-key must be a Stripe TEST secret key (sk_test_...)");
        }
        this.secretKey = secretKey;
    }

    @Override
    public GatewayRefundResult refund(GatewayRefundRequest request) {
        RequestOptions options = RequestOptions.builder()
                .setApiKey(secretKey)
                .setIdempotencyKey(request.idempotencyKey())
                .build();

        RefundCreateParams params = RefundCreateParams.builder()
                .setPaymentIntent(request.gatewayPaymentId())
                .setAmount(request.amountMinor())
                .build();

        try {
            Refund refund = Refund.create(params, options);
            return new GatewayRefundResult(refund.getId());
        } catch (InvalidRequestException e) {
            log.info("Stripe denied refund: code={} message={}", e.getCode(), e.getMessage());
            throw new RefundDeniedException(e.getCode() != null ? e.getCode() : "refund_denied", e.getMessage());
        } catch (ApiConnectionException | ApiException e) {
            throw new RefundGatewayException("Stripe sandbox call failed: " + e.getMessage(), e);
        } catch (StripeException e) {
            throw new RefundGatewayException("Stripe sandbox rejected the request: " + e.getMessage(), e);
        }
    }
}
