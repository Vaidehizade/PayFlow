package com.payflow.refund.stripe;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.UUID;

/** No-API-key default, mirroring payment-initiation-service's SimulatedStripeGatewayClient. Failure behaviour is driven by the client-supplied {@code reason}. */
@Component
@ConditionalOnProperty(name = "payflow.stripe.mode", havingValue = "simulate", matchIfMissing = true)
public class SimulatedStripeRefundGatewayClient implements StripeRefundGatewayClient {

    private static final Logger log = LoggerFactory.getLogger(SimulatedStripeRefundGatewayClient.class);

    @Override
    public GatewayRefundResult refund(GatewayRefundRequest request) {
        String reason = request.reason() == null ? "" : request.reason().toLowerCase(Locale.ROOT);
        log.info("Simulated Stripe refund for gatewayPaymentId='{}' amount={} {} reason='{}'",
                request.gatewayPaymentId(), request.amountMinor(), request.currency(), reason);

        if (reason.contains("timeout")) {
            throw new RefundGatewayException("Simulated gateway timeout issuing refund");
        }
        if (reason.contains("denied")) {
            throw new RefundDeniedException("refund_denied", "The gateway declined to issue this refund.");
        }
        return new GatewayRefundResult("sim_re_" + UUID.randomUUID());
    }
}
