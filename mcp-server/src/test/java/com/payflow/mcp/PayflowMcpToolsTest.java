package com.payflow.mcp;

import com.payflow.mcp.audit.McpAuditRepository;
import com.payflow.mcp.client.*;
import com.payflow.mcp.tools.PayflowMcpTools;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.*;

class PayflowMcpToolsTest {

    @Test
    void refusesRefundWhenPaymentIsNotTestMode() {
        PaymentClient paymentClient = mock(PaymentClient.class);
        RefundClient refundClient = mock(RefundClient.class);
        RagClient ragClient = mock(RagClient.class);
        McpAuditRepository auditRepository = mock(McpAuditRepository.class);
        when(paymentClient.getPayment("pay-1")).thenReturn(
                new PaymentSnapshot("pay-1", "cust-1", 1000, "usd", "SUCCEEDED", "pi_live_1", null, null, false, "2025-01-01"));

        PayflowMcpTools tools = new PayflowMcpTools(paymentClient, refundClient, ragClient, auditRepository);
        String result = tools.refundSandboxPayment("pay-1", 1000, "customer_request");

        assertThat(result).contains("Refused").contains("not a sandbox/test-mode payment");
        verifyNoInteractions(refundClient);
        verify(auditRepository).record(eq("refund_sandbox_payment"), anyString(), eq(false), contains("not a test-mode payment"));
    }

    @Test
    void refusesRefundWhenPaymentIsNotSucceeded() {
        PaymentClient paymentClient = mock(PaymentClient.class);
        RefundClient refundClient = mock(RefundClient.class);
        RagClient ragClient = mock(RagClient.class);
        McpAuditRepository auditRepository = mock(McpAuditRepository.class);
        when(paymentClient.getPayment("pay-2")).thenReturn(
                new PaymentSnapshot("pay-2", "cust-1", 1000, "usd", "FAILED", null, "card_declined", "declined", true, "2025-01-01"));

        PayflowMcpTools tools = new PayflowMcpTools(paymentClient, refundClient, ragClient, auditRepository);
        String result = tools.refundSandboxPayment("pay-2", 1000, "customer_request");

        assertThat(result).contains("Refused").contains("refundable");
        verifyNoInteractions(refundClient);
        verify(auditRepository).record(eq("refund_sandbox_payment"), anyString(), eq(false), anyString());
    }

    @Test
    void issuesRefundWhenPaymentIsSandboxAndSucceeded() {
        PaymentClient paymentClient = mock(PaymentClient.class);
        RefundClient refundClient = mock(RefundClient.class);
        RagClient ragClient = mock(RagClient.class);
        McpAuditRepository auditRepository = mock(McpAuditRepository.class);
        when(paymentClient.getPayment("pay-3")).thenReturn(
                new PaymentSnapshot("pay-3", "cust-1", 1000, "usd", "SUCCEEDED", "sim_pi_1", null, null, true, "2025-01-01"));
        when(refundClient.createRefund(anyString(), eq("pay-3"), anyLong(), anyString())).thenReturn(
                new RefundResponseDto("ref-1", "pay-3", "cust-1", 1000, "usd", "SUCCEEDED", "sim_re_1", null, null, "2025-01-01"));

        PayflowMcpTools tools = new PayflowMcpTools(paymentClient, refundClient, ragClient, auditRepository);
        String result = tools.refundSandboxPayment("pay-3", 1000, "customer_request");

        assertThat(result).contains("SUCCEEDED");
        verify(refundClient).createRefund(anyString(), eq("pay-3"), eq(1000L), eq("customer_request"));
        verify(auditRepository).record(eq("refund_sandbox_payment"), anyString(), eq(true), anyString());
    }

    @Test
    void stillReturnsAResultWhenTheAuditWriteItselfFails() {
        PaymentClient paymentClient = mock(PaymentClient.class);
        RefundClient refundClient = mock(RefundClient.class);
        RagClient ragClient = mock(RagClient.class);
        McpAuditRepository auditRepository = mock(McpAuditRepository.class);
        when(paymentClient.getPayment("pay-4")).thenReturn(
                new PaymentSnapshot("pay-4", "cust-1", 1000, "usd", "SUCCEEDED", "sim_pi_1", null, null, true, "2025-01-01"));
        doThrow(new RuntimeException("db down")).when(auditRepository).record(anyString(), anyString(), anyBoolean(), anyString());

        PayflowMcpTools tools = new PayflowMcpTools(paymentClient, refundClient, ragClient, auditRepository);
        String result = tools.getTransactionStatus("pay-4");

        assertThat(result).contains("SUCCEEDED");
    }
}
