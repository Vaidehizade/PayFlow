package com.payflow.notification.webhook;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.SecureRandom;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/webhooks")
public class WebhookController {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final WebhookSubscriptionRepository subscriptionRepository;
    private final WebhookDeliveryRepository deliveryRepository;

    public WebhookController(WebhookSubscriptionRepository subscriptionRepository,
                              WebhookDeliveryRepository deliveryRepository) {
        this.subscriptionRepository = subscriptionRepository;
        this.deliveryRepository = deliveryRepository;
    }

    /** The signing secret is only ever returned here, at creation time — same as Stripe/GitHub. */
    @PostMapping("/subscriptions")
    public SubscriptionCreatedResponse subscribe(@RequestBody SubscribeRequest request) {
        String secret = generateSecret();
        WebhookSubscription subscription = subscriptionRepository.save(
                new WebhookSubscription(request.url(), secret));
        return new SubscriptionCreatedResponse(subscription.getId(), subscription.getUrl(), secret);
    }

    @GetMapping("/subscriptions")
    public List<SubscriptionResponse> listSubscriptions() {
        return subscriptionRepository.findAll().stream()
                .map(SubscriptionResponse::from)
                .toList();
    }

    @DeleteMapping("/subscriptions/{id}")
    public ResponseEntity<Void> unsubscribe(@PathVariable UUID id) {
        return subscriptionRepository.findById(id)
                .map(subscription -> {
                    subscription.deactivate();
                    subscriptionRepository.save(subscription);
                    return ResponseEntity.noContent().<Void>build();
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/deliveries")
    public List<DeliveryResponse> recentDeliveries() {
        return deliveryRepository.findTop50ByOrderByCreatedAtDesc().stream()
                .map(DeliveryResponse::from)
                .toList();
    }

    private String generateSecret() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        StringBuilder hex = new StringBuilder("whsec_");
        for (byte b : bytes) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    public record SubscribeRequest(String url) {
    }

    public record SubscriptionCreatedResponse(UUID id, String url, String secret) {
    }

    public record SubscriptionResponse(UUID id, String url, boolean active, String createdAt) {
        static SubscriptionResponse from(WebhookSubscription s) {
            return new SubscriptionResponse(s.getId(), s.getUrl(), s.isActive(), s.getCreatedAt().toString());
        }
    }

    public record DeliveryResponse(UUID id, UUID subscriptionId, String eventType, String status,
                                    int attemptCount, String createdAt, String deliveredAt) {
        static DeliveryResponse from(WebhookDelivery d) {
            return new DeliveryResponse(d.getId(), d.getSubscriptionId(), d.getEventType(),
                    d.getStatus().name(), d.getAttemptCount(), d.getCreatedAt().toString(),
                    d.getDeliveredAt() == null ? null : d.getDeliveredAt().toString());
        }
    }
}
