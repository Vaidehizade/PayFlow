package com.payflow.refund;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.payflow.refund.api.CreateRefundRequest;
import com.payflow.refund.api.RefundResponse;
import com.payflow.refund.client.PaymentServiceClient;
import com.payflow.refund.client.PaymentSnapshot;
import com.payflow.refund.domain.RefundPersistenceService;
import com.payflow.refund.domain.RefundService;
import com.payflow.refund.domain.RefundValidationException;
import com.payflow.refund.idempotency.IdempotencyService;
import com.payflow.refund.idempotency.ReservationResult;
import com.payflow.refund.repository.RefundRepository;
import com.payflow.refund.stripe.GatewayRefundResult;
import com.payflow.refund.stripe.RefundDeniedException;
import com.payflow.refund.stripe.ResilientStripeRefundGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class RefundServiceTest {

    private IdempotencyService idempotencyService;
    private PaymentServiceClient paymentServiceClient;
    private ResilientStripeRefundGateway gateway;
    private RefundPersistenceService persistenceService;
    private RefundRepository refundRepository;
    private RefundService refundService;

    private static final String BODY = "{\"paymentId\":\"pay-1\",\"amountMinor\":500,\"reason\":\"customer_request\"}";

    @BeforeEach
    void setUp() {
        idempotencyService = mock(IdempotencyService.class);
        paymentServiceClient = mock(PaymentServiceClient.class);
        gateway = mock(ResilientStripeRefundGateway.class);
        persistenceService = mock(RefundPersistenceService.class);
        refundRepository = mock(RefundRepository.class);
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        refundService = new RefundService(idempotencyService, paymentServiceClient, gateway, persistenceService,
                refundRepository, objectMapper);

        when(idempotencyService.reserve(anyString(), anyString())).thenReturn(ReservationResult.proceed());
        when(paymentServiceClient.getPayment("pay-1"))
                .thenReturn(new PaymentSnapshot("pay-1", "cust-1", 1000, "usd", "SUCCEEDED", "sim_pi_1"));
    }

    @Test
    void successfulRefundIsPersistedAndIdempotencyCompleted() {
        when(refundRepository.sumAmountByPaymentIdAndStatus(eq("pay-1"), any())).thenReturn(0L);
        when(gateway.refund(any())).thenReturn(new GatewayRefundResult("sim_re_1"));

        CreateRefundRequest request = new CreateRefundRequest("pay-1", 500, "customer_request");
        RefundResponse response = refundService.createRefund("key-1", BODY, request, "corr-1");

        assertThat(response.status()).isEqualTo("SUCCEEDED");
        verify(persistenceService).saveWithOutboxEvent(any(), eq("corr-1"));
        verify(idempotencyService).complete(eq("key-1"), eq(200), anyString());
    }

    @Test
    void refundExceedingRemainingAmountIsRejectedBeforeCallingGateway() {
        when(refundRepository.sumAmountByPaymentIdAndStatus(eq("pay-1"), any())).thenReturn(800L);

        CreateRefundRequest request = new CreateRefundRequest("pay-1", 500, "customer_request");

        assertThatThrownBy(() -> refundService.createRefund("key-2", BODY, request, "corr-2"))
                .isInstanceOf(RefundValidationException.class);
        verifyNoInteractions(gateway);
    }

    @Test
    void gatewayDenialIsRecordedAsFailedRefund() {
        when(refundRepository.sumAmountByPaymentIdAndStatus(eq("pay-1"), any())).thenReturn(0L);
        when(gateway.refund(any())).thenThrow(new RefundDeniedException("refund_denied", "denied"));

        CreateRefundRequest request = new CreateRefundRequest("pay-1", 500, "customer_request");
        RefundResponse response = refundService.createRefund("key-3", BODY, request, "corr-3");

        assertThat(response.status()).isEqualTo("FAILED");
        assertThat(response.failureCode()).isEqualTo("refund_denied");
    }
}
