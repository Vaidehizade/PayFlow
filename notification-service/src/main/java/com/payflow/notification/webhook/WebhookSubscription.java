package com.payflow.notification.webhook;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Real production pattern (this is how Stripe/GitHub webhooks work): a merchant registers a
 * URL, gets a signing secret back exactly once, and every event gets POSTed to them with an
 * HMAC signature of the body so they can verify it actually came from us.
 */
@Entity
@Table(name = "webhook_subscriptions")
public class WebhookSubscription {

    @Id
    private UUID id;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String url;

    @Column(nullable = false, length = 64)
    private String secret;

    @Column(nullable = false)
    private boolean active;

    @Column(nullable = false)
    private Instant createdAt;

    protected WebhookSubscription() {
        // JPA
    }

    public WebhookSubscription(String url, String secret) {
        this.id = UUID.randomUUID();
        this.url = url;
        this.secret = secret;
        this.active = true;
        this.createdAt = Instant.now();
    }

    public void deactivate() {
        this.active = false;
    }

    public UUID getId() {
        return id;
    }

    public String getUrl() {
        return url;
    }

    public String getSecret() {
        return secret;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
