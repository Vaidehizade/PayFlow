package com.payflow.notification.api;

import com.payflow.notification.domain.Notification;
import com.payflow.notification.domain.NotificationRepository;
import com.payflow.notification.stream.SseBroadcaster;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@RestController
public class NotificationController {

    private final NotificationRepository repository;
    private final SseBroadcaster sseBroadcaster;

    public NotificationController(NotificationRepository repository, SseBroadcaster sseBroadcaster) {
        this.repository = repository;
        this.sseBroadcaster = sseBroadcaster;
    }

    /**
     * Genuinely live: every connected browser tab gets every notification the moment its
     * database transaction commits, regardless of which service/customer/MCP tool caused it.
     * "/stream" is matched ahead of the "{recipientId}" pattern below because Spring MVC always
     * prefers the more specific literal path.
     */
    @GetMapping(value = "/notifications/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        return sseBroadcaster.subscribe();
    }

    @GetMapping("/notifications/{recipientId}")
    public List<NotificationResponse> getNotifications(@PathVariable String recipientId) {
        return repository.findTop50ByRecipientIdOrderByCreatedAtDesc(recipientId).stream()
                .map(NotificationResponse::from)
                .toList();
    }

    public record NotificationResponse(String eventType, String channel, String message, String createdAt) {
        static NotificationResponse from(Notification n) {
            return new NotificationResponse(n.getEventType(), n.getChannel(), n.getMessage(), n.getCreatedAt().toString());
        }
    }
}
