package com.payflow.notification.stream;

import org.springframework.context.ApplicationEvent;

/**
 * Published inside NotificationService's transaction, consumed by SseBroadcastListener AFTER
 * that transaction commits (see @TransactionalEventListener there) — a browser subscriber should
 * never see a notification that the database transaction creating it ends up rolling back.
 */
public class NotificationPersistedEvent extends ApplicationEvent {

    private final LiveEvent liveEvent;

    public NotificationPersistedEvent(Object source, LiveEvent liveEvent) {
        super(source);
        this.liveEvent = liveEvent;
    }

    public LiveEvent getLiveEvent() {
        return liveEvent;
    }
}
