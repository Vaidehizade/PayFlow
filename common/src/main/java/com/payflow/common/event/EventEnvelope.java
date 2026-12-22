package com.payflow.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Transport envelope every Kafka message on every PayFlow topic uses.
 *
 * Deliberately NOT generic over a payload type: producer and consumer live in different
 * Maven modules (different bounded contexts), and binding them to one shared Java class would
 * recreate the "distributed monolith" problem event-driven architecture is supposed to avoid.
 * Each service serializes its own payload to {@code payload} (a JSON string) and each consumer
 * deserializes it into its own local DTO, keyed off {@code eventType}. In a real production
 * system this boundary is where a schema registry (Avro/Protobuf) would enforce compatibility.
 */
public record EventEnvelope(
        String eventId,
        String eventType,
        String aggregateId,
        String correlationId,
        Instant occurredAt,
        String payload
) {

    public static EventEnvelope create(String eventType, String aggregateId, String correlationId, String payloadJson) {
        return new EventEnvelope(
                UUID.randomUUID().toString(),
                eventType,
                aggregateId,
                correlationId,
                Instant.now(),
                payloadJson
        );
    }
}
