package com.payflow.payment.stripe;

import com.stripe.exception.ApiConnectionException;
import com.stripe.exception.ApiException;
import com.stripe.exception.CardException;
import com.stripe.exception.RateLimitException;
import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;
import com.stripe.net.RequestOptions;
import com.stripe.param.PaymentIntentCreateParams;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Talks to the REAL Stripe test-mode API (never live mode — see {@code payflow.stripe.secret-key}
 * which must start with {@code sk_test_}). Opt in with {@code payflow.stripe.mode=live}. Only
 * fake data ever reaches this class; no real card data is ever accepted or stored by this project.
 */
@Component
@ConditionalOnProperty(name = "payflow.stripe.mode", havingValue = "live")
public class RealStripeGatewayClient implements StripeGatewayClient {

    private static final Logger log = LoggerFactory.getLogger(RealStripeGatewayClient.class);

    private final String secretKey;

    public RealStripeGatewayClient(@Value("${payflow.stripe.secret-key}") String secretKey) {
        if (secretKey == null || !secretKey.startsWith("sk_test_")) {
            throw new IllegalStateException("payflow.stripe.secret-key must be a Stripe TEST secret key (sk_test_...)");
        }
        this.secretKey = secretKey;
    }

    @Override
    public GatewayChargeResult charge(GatewayChargeRequest request) {
        RequestOptions options = RequestOptions.builder()
                .setApiKey(secretKey)
                .setIdempotencyKey(request.idempotencyKey())
                .build();

        PaymentIntentCreateParams params = PaymentIntentCreateParams.builder()
                .setAmount(request.amountMinor())
                .setCurrency(request.currency().toLowerCase())
                .setPaymentMethod(request.paymentMethodToken())
                .addPaymentMethodType("card")
                .setConfirm(true)
                .setOffSession(true)
                .build();

        try {
            PaymentIntent intent = PaymentIntent.create(params, options);
            return new GatewayChargeResult(intent.getId());
        } catch (CardException e) {
            log.info("Stripe card declined: code={} message={}", e.getCode(), e.getMessage());
            throw new CardDeclinedException(e.getCode() != null ? e.getCode() : "card_declined", e.getMessage());
        } catch (ApiConnectionException | RateLimitException | ApiException e) {
            throw new PaymentGatewayException("Stripe sandbox call failed: " + e.getMessage(), e);
        } catch (StripeException e) {
            throw new PaymentGatewayException("Stripe sandbox rejected the request: " + e.getMessage(), e);
        }
    }
}
