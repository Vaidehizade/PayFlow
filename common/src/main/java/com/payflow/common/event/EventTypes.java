package com.payflow.common.event;

/** String constants for {@link EventEnvelope#eventType()} values, shared so producers and consumers never typo them. */
public final class EventTypes {

    public static final String PAYMENT_INITIATED = "PaymentInitiated";
    public static final String PAYMENT_SUCCEEDED = "PaymentSucceeded";
    public static final String PAYMENT_FAILED = "PaymentFailed";

    public static final String REFUND_REQUESTED = "RefundRequested";
    public static final String REFUND_SUCCEEDED = "RefundSucceeded";
    public static final String REFUND_FAILED = "RefundFailed";
    public static final String REFUND_COMPENSATED = "RefundCompensated";

    /** Published by ledger-service when it refuses to post a RefundSucceeded event's ledger entries (see LedgerPostingService). Triggers refund-service's saga compensation. */
    public static final String REFUND_LEDGER_REJECTED = "RefundLedgerRejected";

    private EventTypes() {
    }
}
