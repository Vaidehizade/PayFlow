package com.payflow.refund.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.common.error.NotFoundException;
import com.payflow.common.idempotency.RequestFingerprint;
import com.payflow.refund.api.CreateRefundRequest;
import com.payflow.refund.api.RefundResponse;
import com.payflow.refund.client.PaymentServiceClient;
import com.payflow.refund.client.PaymentSnapshot;
import com.payflow.refund.idempotency.IdempotencyService;
import com.payflow.refund.idempotency.ReservationResult;
import com.payflow.refund.repository.RefundRepository;
import com.payflow.refund.stripe.GatewayRefundRequest;
import com.payflow.refund.stripe.RefundDeniedException;
import com.payflow.refund.stripe.RefundGatewayException;
import com.payflow.refund.stripe.ResilientStripeRefundGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class RefundService {

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);

    private final IdempotencyService idempotencyService;
    private final PaymentServiceClient paymentServiceClient;
    private final ResilientStripeRefundGateway gateway;
    private final RefundPersistenceService persistenceService;
    private final RefundRepository refundRepository;
    private final ObjectMapper objectMapper;

    public RefundService(IdempotencyService idempotencyService, PaymentServiceClient paymentServiceClient,
                          ResilientStripeRefundGateway gateway, RefundPersistenceService persistenceService,
                          RefundRepository refundRepository, ObjectMapper objectMapper) {
        this.idempotencyService = idempotencyService;
        this.paymentServiceClient = paymentServiceClient;
        this.gateway = gateway;
        this.persistenceService = persistenceService;
        this.refundRepository = refundRepository;
        this.objectMapper = objectMapper;
    }

    public RefundResponse createRefund(String idempotencyKey, String rawRequestBody,
                                        CreateRefundRequest request, String correlationId) {
        String fingerprint = RequestFingerprint.sha256(rawRequestBody);

        ReservationResult reservation = idempotencyService.reserve(idempotencyKey, fingerprint);
        if (reservation.replay()) {
            log.info("Idempotency-Key '{}' replay for refund — returning cached response", idempotencyKey);
            return readJson(reservation.cachedResponseBody());
        }

        // Synchronous validation against the current state of the original payment (see
        // PaymentServiceClient's javadoc for why this is a REST call, not an event).
        PaymentSnapshot payment = paymentServiceClient.getPayment(request.paymentId());
        validateRefundable(payment, request.amountMinor());

        Refund refund = new Refund(UUID.randomUUID(), request.paymentId(), payment.customerId(),
                payment.gatewayPaymentId(), request.amountMinor(), payment.currency());

        try {
            var result = gateway.refund(new GatewayRefundRequest(
                    idempotencyKey, payment.gatewayPaymentId(), request.amountMinor(), payment.currency(), request.reason()));
            refund.markSucceeded(result.gatewayRefundId());
        } catch (RefundDeniedException denied) {
            refund.markFailed(denied.getFailureCode(), denied.getMessage());
        } catch (RefundGatewayException gatewayDown) {
            refund.markFailed("gateway_unavailable", gatewayDown.getMessage());
        }

        persistenceService.saveWithOutboxEvent(refund, correlationId);

        RefundResponse response = RefundResponse.from(refund);
        idempotencyService.complete(idempotencyKey, 200, writeJson(response));
        return response;
    }

    public RefundResponse getRefund(UUID id) {
        Refund refund = refundRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("No refund found with id " + id));
        return RefundResponse.from(refund);
    }

    private void validateRefundable(PaymentSnapshot payment, long requestedAmountMinor) {
        if (!"SUCCEEDED".equals(payment.status())) {
            throw new RefundValidationException("PAYMENT_NOT_SUCCEEDED",
                    "Payment %s is not in a refundable (SUCCEEDED) state".formatted(payment.id()));
        }
        long alreadyRefunded = refundRepository.sumAmountByPaymentIdAndStatus(payment.id(), RefundStatus.SUCCEEDED);
        if (alreadyRefunded + requestedAmountMinor > payment.amountMinor()) {
            throw new RefundValidationException("REFUND_EXCEEDS_PAYMENT",
                    "Refund of %d would exceed payment %s's remaining refundable amount (%d already refunded of %d)"
                            .formatted(requestedAmountMinor, payment.id(), alreadyRefunded, payment.amountMinor()));
        }
    }

    private String writeJson(RefundResponse response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize refund response", e);
        }
    }

    private RefundResponse readJson(String json) {
        try {
            return objectMapper.readValue(json, RefundResponse.class);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize cached idempotent response", e);
        }
    }
}
