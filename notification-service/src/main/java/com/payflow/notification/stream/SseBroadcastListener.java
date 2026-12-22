package com.payflow.notification.stream;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class SseBroadcastListener {

    private final SseBroadcaster broadcaster;

    public SseBroadcastListener(SseBroadcaster broadcaster) {
        this.broadcaster = broadcaster;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onNotificationPersisted(NotificationPersistedEvent event) {
        broadcaster.broadcast(event.getLiveEvent());
    }
}
