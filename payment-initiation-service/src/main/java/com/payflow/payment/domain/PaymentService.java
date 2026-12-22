package com.payflow.payment.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.common.error.NotFoundException;
import com.payflow.common.idempotency.RequestFingerprint;
import com.payflow.payment.api.CreatePaymentRequest;
import com.payflow.payment.api.PaymentResponse;
import com.payflow.payment.fraud.FraudCheckResult;
import com.payflow.payment.fraud.ResilientFraudGateway;
import com.payflow.payment.idempotency.IdempotencyService;
import com.payflow.payment.idempotency.ReservationResult;
import com.payflow.payment.repository.PaymentRepository;
import com.payflow.payment.stripe.CardDeclinedException;
import com.payflow.payment.stripe.GatewayChargeRequest;
import com.payflow.payment.stripe.PaymentGatewayException;
import com.payflow.payment.stripe.ResilientStripeGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final IdempotencyService idempotencyService;
    private final ResilientFraudGateway fraudGateway;
    private final ResilientStripeGateway gateway;
    private final PaymentPersistenceService persistenceService;
    private final PaymentRepository paymentRepository;
    private final ObjectMapper objectMapper;

    public PaymentService(IdempotencyService idempotencyService,
                           ResilientFraudGateway fraudGateway,
                           ResilientStripeGateway gateway,
                           PaymentPersistenceService persistenceService,
                           PaymentRepository paymentRepository,
                           ObjectMapper objectMapper) {
        this.idempotencyService = idempotencyService;
        this.fraudGateway = fraudGateway;
        this.gateway = gateway;
        this.persistenceService = persistenceService;
        this.paymentRepository = paymentRepository;
        this.objectMapper = objectMapper;
    }

    /**
     * @param rawRequestBody the exact bytes the client sent, used only to fingerprint the
     *                        Idempotency-Key (see {@link RequestFingerprint}) — never parsed twice.
     */
    public PaymentResponse createPayment(String idempotencyKey, String rawRequestBody,
                                          CreatePaymentRequest request, String correlationId) {
        String fingerprint = RequestFingerprint.sha256(rawRequestBody);

        ReservationResult reservation = idempotencyService.reserve(idempotencyKey, fingerprint);
        if (reservation.replay()) {
            log.info("Idempotency-Key '{}' replay — returning cached response, gateway not called again", idempotencyKey);
            return readJson(reservation.cachedResponseBody());
        }

        Payment payment = new Payment(UUID.randomUUID(), request.customerId(), request.amountMinor(),
                request.currency(), true);

        // Deliberately outside any DB transaction: this can be slow, and we never want a DB
        // transaction (and its row locks) open while waiting on an external HTTP call.
        FraudCheckResult fraudResult = fraudGateway.check(request.customerId(), request.amountMinor(), request.currency());
        if (fraudResult.blocked()) {
            // Never even call the gateway for a blocked charge — no point spending a Stripe call
            // (real or simulated) on something we've already decided not to process.
            payment.markFailed("fraud_blocked", "Blocked by fraud check: " + fraudResult.reason());
        } else {
            try {
                var result = gateway.charge(new GatewayChargeRequest(
                        idempotencyKey, request.amountMinor(), request.currency(), request.paymentMethodToken()));
                payment.markSucceeded(result.gatewayPaymentId());
            } catch (CardDeclinedException declined) {
                payment.markFailed(declined.getFailureCode(), declined.getMessage());
            } catch (PaymentGatewayException gatewayDown) {
                payment.markFailed("gateway_unavailable", gatewayDown.getMessage());
            }
        }

        persistenceService.saveWithOutboxEvent(payment, correlationId);

        PaymentResponse response = PaymentResponse.from(payment);
        idempotencyService.complete(idempotencyKey, 200, writeJson(response));
        return response;
    }

    public PaymentResponse getPayment(UUID paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new NotFoundException("No payment found with id " + paymentId));
        return PaymentResponse.from(payment);
    }

    public List<PaymentResponse> listFailedPayments(Instant since, int limit) {
        return paymentRepository.findByStatusAndCreatedAtAfterOrderByCreatedAtDesc(PaymentStatus.FAILED, since)
                .stream()
                .limit(limit)
                .map(PaymentResponse::from)
                .toList();
    }

    private String writeJson(PaymentResponse response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize payment response", e);
        }
    }

    private PaymentResponse readJson(String json) {
        try {
            return objectMapper.readValue(json, PaymentResponse.class);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize cached idempotent response", e);
        }
    }
}
