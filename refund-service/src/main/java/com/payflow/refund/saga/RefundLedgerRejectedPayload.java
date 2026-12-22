package com.payflow.refund.saga;

/** Local copy of the JSON shape ledger-service publishes when it rejects a refund's ledger posting. */
public record RefundLedgerRejectedPayload(String refundId, String paymentId, String reason) {
}
