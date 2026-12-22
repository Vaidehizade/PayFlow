package com.payflow.refund.domain;

public enum RefundStatus {
    /** Gateway call succeeded, awaiting downstream ledger confirmation isn't tracked explicitly — SUCCEEDED is set as soon as the gateway confirms; see FAILED_COMPENSATED for the one case that reverses it. */
    SUCCEEDED,
    /** The gateway call itself failed or was declined — nothing downstream happened, no compensation needed. */
    FAILED,
    /** The gateway refund succeeded, but ledger-service rejected posting it (e.g. would have driven an account balance invalid). Flagged for manual reconciliation. */
    FAILED_COMPENSATED
}
