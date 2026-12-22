package com.payflow.ledger.event;

/** Published on refund.events when ledger-service refuses to post a refund's entries (see LedgerPostingService.postRefundSucceeded). */
public record RefundLedgerRejectedPayload(String refundId, String paymentId, String reason) {
}
