package com.payflow.notification.stream;

import java.time.Instant;

/** What gets pushed to live SSE subscribers — a trimmed view of a Notification, not the entity itself. */
public record LiveEvent(String eventType, String recipientId, String channel, String message, Instant occurredAt) {
}
