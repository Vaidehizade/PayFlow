package com.payflow.payment.stripe;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.UUID;

/**
 * Default adapter — no Stripe account or API key required, so the whole platform runs end to
 * end with {@code docker compose up} alone. The failure behaviour is driven by a convention on
 * {@code paymentMethodToken} (mirroring Stripe's own documented test tokens like
 * {@code pm_card_chargeDeclined}) so every failure path is reproducible on demand instead of
 * random. Swap {@code payflow.stripe.mode=live} + a real test secret key to hit the real Stripe
 * sandbox with {@link RealStripeGatewayClient} — same interface, same callers.
 */
@Component
@ConditionalOnProperty(name = "payflow.stripe.mode", havingValue = "simulate", matchIfMissing = true)
public class SimulatedStripeGatewayClient implements StripeGatewayClient {

    private static final Logger log = LoggerFactory.getLogger(SimulatedStripeGatewayClient.class);

    @Override
    public GatewayChargeResult charge(GatewayChargeRequest request) {
        String token = request.paymentMethodToken() == null
                ? ""
                : request.paymentMethodToken().toLowerCase(Locale.ROOT);

        log.info("Simulated Stripe charge for token='{}' amount={} {}", token, request.amountMinor(), request.currency());

        if (token.contains("timeout")) {
            throw new PaymentGatewayException("Simulated gateway timeout talking to Stripe sandbox");
        }
        if (token.contains("networkerror")) {
            throw new PaymentGatewayException("Simulated network error talking to Stripe sandbox");
        }
        if (token.contains("declined") || token.contains("decline")) {
            throw new CardDeclinedException("card_declined", "Your card was declined.");
        }
        if (token.contains("insufficientfunds") || token.contains("insufficient_funds")) {
            throw new CardDeclinedException("insufficient_funds", "Your card has insufficient funds.");
        }
        if (token.contains("fraud")) {
            throw new CardDeclinedException("fraud_suspected", "This payment was flagged as potentially fraudulent.");
        }
        if (token.contains("currencymismatch") || token.contains("currency_mismatch")) {
            throw new CardDeclinedException("currency_mismatch", "The charge currency does not match the card's supported currency.");
        }
        if (token.contains("duplicate")) {
            throw new CardDeclinedException("duplicate_payment", "A payment with the same amount and card was just processed.");
        }

        return new GatewayChargeResult("sim_pi_" + UUID.randomUUID());
    }
}
