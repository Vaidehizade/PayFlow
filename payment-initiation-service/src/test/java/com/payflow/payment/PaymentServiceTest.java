package com.payflow.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.payflow.payment.api.CreatePaymentRequest;
import com.payflow.payment.api.PaymentResponse;
import com.payflow.payment.domain.PaymentPersistenceService;
import com.payflow.payment.domain.PaymentService;
import com.payflow.payment.fraud.FraudCheckResult;
import com.payflow.payment.fraud.ResilientFraudGateway;
import com.payflow.payment.idempotency.IdempotencyService;
import com.payflow.payment.idempotency.ReservationResult;
import com.payflow.payment.repository.PaymentRepository;
import com.payflow.payment.stripe.CardDeclinedException;
import com.payflow.payment.stripe.GatewayChargeResult;
import com.payflow.payment.stripe.ResilientStripeGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PaymentServiceTest {

    private IdempotencyService idempotencyService;
    private ResilientFraudGateway fraudGateway;
    private ResilientStripeGateway gateway;
    private PaymentPersistenceService persistenceService;
    private PaymentService paymentService;

    private static final String REQUEST_BODY =
            "{\"customerId\":\"cust_1\",\"amountMinor\":1000,\"currency\":\"usd\",\"paymentMethodToken\":\"pm_card_visa\"}";

    @BeforeEach
    void setUp() {
        idempotencyService = mock(IdempotencyService.class);
        fraudGateway = mock(ResilientFraudGateway.class);
        when(fraudGateway.check(anyString(), anyLong(), anyString())).thenReturn(FraudCheckResult.allow("within_normal_limits"));
        gateway = mock(ResilientStripeGateway.class);
        persistenceService = mock(PaymentPersistenceService.class);
        PaymentRepository paymentRepository = mock(PaymentRepository.class);
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        paymentService = new PaymentService(idempotencyService, fraudGateway, gateway, persistenceService, paymentRepository, objectMapper);
    }

    @Test
    void replayReturnsCachedResponseWithoutCallingGatewayAgain() {
        String cachedJson = "{\"id\":\"11111111-1111-1111-1111-111111111111\",\"customerId\":\"cust_1\"," +
                "\"amountMinor\":1000,\"currency\":\"usd\",\"status\":\"SUCCEEDED\",\"gatewayPaymentId\":\"sim_pi_abc\"," +
                "\"failureCode\":null,\"failureMessage\":null,\"createdAt\":\"2025-01-01T00:00:00Z\"}";
        when(idempotencyService.reserve(eq("key-1"), anyString())).thenReturn(ReservationResult.replay(200, cachedJson));

        CreatePaymentRequest request = new CreatePaymentRequest("cust_1", 1000, "usd", "pm_card_visa");
        PaymentResponse response = paymentService.createPayment("key-1", REQUEST_BODY, request, "corr-1");

        assertThat(response.status()).isEqualTo("SUCCEEDED");
        verifyNoInteractions(gateway);
        verifyNoInteractions(persistenceService);
        verify(idempotencyService, never()).complete(anyString(), anyInt(), anyString());
    }

    @Test
    void newRequestChargesGatewayPersistsAndCompletesIdempotencyRecord() {
        when(idempotencyService.reserve(eq("key-2"), anyString())).thenReturn(ReservationResult.proceed());
        when(gateway.charge(any())).thenReturn(new GatewayChargeResult("sim_pi_123"));

        CreatePaymentRequest request = new CreatePaymentRequest("cust_1", 1000, "usd", "pm_card_visa");
        PaymentResponse response = paymentService.createPayment("key-2", REQUEST_BODY, request, "corr-2");

        assertThat(response.status()).isEqualTo("SUCCEEDED");
        assertThat(response.gatewayPaymentId()).isEqualTo("sim_pi_123");
        verify(persistenceService, times(1)).saveWithOutboxEvent(any(), eq("corr-2"));
        verify(idempotencyService, times(1)).complete(eq("key-2"), eq(200), anyString());
    }

    @Test
    void cardDeclinedIsRecordedAsFailedPaymentNotThrownToCaller() {
        when(idempotencyService.reserve(eq("key-3"), anyString())).thenReturn(ReservationResult.proceed());
        when(gateway.charge(any())).thenThrow(new CardDeclinedException("card_declined", "Your card was declined."));

        CreatePaymentRequest request = new CreatePaymentRequest("cust_1", 1000, "usd", "pm_card_declined");
        PaymentResponse response = paymentService.createPayment("key-3", REQUEST_BODY, request, "corr-3");

        assertThat(response.status()).isEqualTo("FAILED");
        assertThat(response.failureCode()).isEqualTo("card_declined");
        verify(persistenceService, times(1)).saveWithOutboxEvent(any(), eq("corr-3"));
    }

    @Test
    void fraudBlockedChargeIsRecordedAsFailedWithoutEverCallingTheGateway() {
        when(idempotencyService.reserve(eq("key-4"), anyString())).thenReturn(ReservationResult.proceed());
        when(fraudGateway.check(anyString(), anyLong(), anyString())).thenReturn(FraudCheckResult.block("amount_exceeds_threshold"));

        CreatePaymentRequest request = new CreatePaymentRequest("cust_1", 1000, "usd", "pm_card_visa");
        PaymentResponse response = paymentService.createPayment("key-4", REQUEST_BODY, request, "corr-4");

        assertThat(response.status()).isEqualTo("FAILED");
        assertThat(response.failureCode()).isEqualTo("fraud_blocked");
        verifyNoInteractions(gateway);
        verify(persistenceService, times(1)).saveWithOutboxEvent(any(), eq("corr-4"));
    }
}
