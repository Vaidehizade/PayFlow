package com.payflow.notification.webhook;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.notification.stream.LiveEvent;
import com.payflow.notification.stream.NotificationPersistedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * Fans out every persisted notification to every active webhook subscription — same trigger
 * (NotificationPersistedEvent, AFTER_COMMIT) as the live SSE broadcaster, just a different
 * delivery mechanism. Deliberately NOT wrapped in a Resilience4j circuit breaker: a merchant's
 * endpoint being down is THEIR problem, not a sign our own dependency is unhealthy, so there's
 * no "stop calling it for a while to protect ourselves" semantic that applies here — a plain
 * bounded retry is enough.
 */
@Component
public class WebhookDispatcher {

    private static final Logger log = LoggerFactory.getLogger(WebhookDispatcher.class);
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int MAX_ATTEMPTS = 3;

    private final WebhookSubscriptionRepository subscriptionRepository;
    private final WebhookDeliveryRecorder deliveryRecorder;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public WebhookDispatcher(WebhookSubscriptionRepository subscriptionRepository,
                              WebhookDeliveryRecorder deliveryRecorder,
                              ObjectMapper objectMapper,
                              RestClient.Builder restClientBuilder) {
        this.subscriptionRepository = subscriptionRepository;
        this.deliveryRecorder = deliveryRecorder;
        this.objectMapper = objectMapper;
        this.restClient = restClientBuilder.build();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onNotificationPersisted(NotificationPersistedEvent event) {
        List<WebhookSubscription> subscriptions = subscriptionRepository.findByActiveTrue();
        if (subscriptions.isEmpty()) {
            return;
        }
        String payload = serialize(event.getLiveEvent());
        for (WebhookSubscription subscription : subscriptions) {
            deliver(subscription, event.getLiveEvent().eventType(), payload);
        }
    }

    private String serialize(LiveEvent liveEvent) {
        try {
            return objectMapper.writeValueAsString(liveEvent);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize webhook payload", e);
        }
    }

    private void deliver(WebhookSubscription subscription, String eventType, String payload) {
        WebhookDelivery delivery = new WebhookDelivery(subscription.getId(), eventType, payload);
        String signature = sign(payload, subscription.getSecret());

        boolean succeeded = false;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS && !succeeded; attempt++) {
            try {
                restClient.post()
                        .uri(subscription.getUrl())
                        .header("Content-Type", "application/json")
                        .header("X-PayFlow-Signature", signature)
                        .body(payload)
                        .retrieve()
                        .toBodilessEntity();
                succeeded = true;
            } catch (Exception e) {
                log.warn("Webhook delivery attempt {}/{} to {} failed: {}",
                        attempt, MAX_ATTEMPTS, subscription.getUrl(), e.getMessage());
            }
            delivery.recordAttempt(succeeded);
        }
        deliveryRecorder.record(delivery);
    }

    private String sign(String payload, String secret) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("Failed to sign webhook payload", e);
        }
    }
}
