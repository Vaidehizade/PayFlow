package com.payflow.notification.stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * This is what makes the dashboard genuinely live: every browser tab with an open
 * EventSource holds one SseEmitter here, and every notification — regardless of which browser,
 * curl call, or MCP tool caused it — gets pushed to all of them. In-memory and single-instance
 * only (fine for a demo); a real deployment with more than one notification-service replica
 * would need a shared fan-out (e.g. a Kafka topic per browser session, or Redis pub/sub) since
 * a subscriber connected to replica A never sees events a client happened to publish via
 * replica B.
 */
@Component
public class SseBroadcaster {

    private static final Logger log = LoggerFactory.getLogger(SseBroadcaster.class);

    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();

    public SseEmitter subscribe() {
        SseEmitter emitter = new SseEmitter(0L); // 0 = no timeout; connection stays open until the client disconnects
        emitters.add(emitter);
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(e -> emitters.remove(emitter));

        try {
            emitter.send(SseEmitter.event().name("connected").data("ok"));
        } catch (IOException e) {
            emitters.remove(emitter);
        }
        return emitter;
    }

    public void broadcast(LiveEvent event) {
        List<SseEmitter> dead = new java.util.ArrayList<>();
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name("notification").data(event));
            } catch (IOException e) {
                dead.add(emitter);
            }
        }
        emitters.removeAll(dead);
        if (!emitters.isEmpty()) {
            log.debug("Broadcast {} to {} live subscriber(s)", event.eventType(), emitters.size());
        }
    }
}
