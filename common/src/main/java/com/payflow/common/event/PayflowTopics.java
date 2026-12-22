package com.payflow.common.event;

/** Central registry of Kafka topic names so every service names a topic the same way. */
public final class PayflowTopics {

    public static final String PAYMENT_EVENTS = "payment.events";
    public static final String REFUND_EVENTS = "refund.events";
    public static final String NOTIFICATION_EVENTS = "notification.events";

    public static final String PAYMENT_EVENTS_DLT = PAYMENT_EVENTS + ".dlt";
    public static final String REFUND_EVENTS_DLT = REFUND_EVENTS + ".dlt";
    public static final String NOTIFICATION_EVENTS_DLT = NOTIFICATION_EVENTS + ".dlt";

    private PayflowTopics() {
    }
}
