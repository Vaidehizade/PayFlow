package com.payflow.notification.domain;

import com.payflow.notification.consumer.ProcessedEvent;
import com.payflow.notification.consumer.ProcessedEventRepository;
import com.payflow.notification.stream.LiveEvent;
import com.payflow.notification.stream.NotificationPersistedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Deliberately NOT a real email/SMS integration — the point of this service is to demonstrate
 * the consumer-side plumbing (dedupe, retry, DLQ) every Kafka consumer in this platform shares,
 * not to wire up a third-party notification provider. "Sending" a notification means: persist a
 * row (so the dashboard / an interviewer can see it happened) and log it.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notificationRepository;
    private final ProcessedEventRepository processedEventRepository;
    private final ApplicationEventPublisher eventPublisher;

    public NotificationService(NotificationRepository notificationRepository,
                                ProcessedEventRepository processedEventRepository,
                                ApplicationEventPublisher eventPublisher) {
        this.notificationRepository = notificationRepository;
        this.processedEventRepository = processedEventRepository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public boolean send(String eventId, String eventType, String recipientId, String channel, String message) {
        if (processedEventRepository.existsById(eventId)) {
            return false;
        }
        notificationRepository.save(new Notification(eventId, eventType, recipientId, channel, message));
        processedEventRepository.save(new ProcessedEvent(eventId));
        log.info("[{} -> {}] {}", channel, recipientId, message);

        // Published now, but SseBroadcastListener only actually pushes to live browser
        // subscribers AFTER this transaction commits — a subscriber should never see a
        // notification whose own database write ends up rolling back.
        eventPublisher.publishEvent(new NotificationPersistedEvent(this,
                new LiveEvent(eventType, recipientId, channel, message, Instant.now())));
        return true;
    }
}
