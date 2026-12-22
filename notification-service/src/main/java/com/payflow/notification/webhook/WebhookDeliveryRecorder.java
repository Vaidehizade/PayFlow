package com.payflow.notification.webhook;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Exists only because of a Spring gotcha: WebhookDispatcher.onNotificationPersisted runs as an
 * AFTER_COMMIT transaction-event-listener callback, and Spring can still see leftover
 * transaction synchronization from the just-finished transaction at that point. A plain
 * repository.save() there "participates" in that already-physically-committed transaction
 * instead of starting a new one, and Hibernate rejects it with "no transaction is in progress".
 * REQUIRES_NEW forces a genuinely fresh transaction regardless — and it has to live on a
 * separate bean, since calling an annotated method via "this." from WebhookDispatcher would
 * bypass the Spring AOP proxy entirely (same self-invocation trap as the Resilience4j annotations
 * elsewhere in this platform).
 */
@Service
public class WebhookDeliveryRecorder {

    private final WebhookDeliveryRepository deliveryRepository;

    public WebhookDeliveryRecorder(WebhookDeliveryRepository deliveryRepository) {
        this.deliveryRepository = deliveryRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(WebhookDelivery delivery) {
        deliveryRepository.save(delivery);
    }
}
