package com.ticketflow.messaging;

import java.time.Instant;
import java.util.UUID;

/**
 * The JSON envelope of every TicketFlow Kafka message:
 * <pre>
 * {"eventId":"&lt;uuid&gt;", "type":"BookingCreated", "version":1,
 *  "occurredAt":"2026-11-20T20:00:00.123Z", "payload":{...}}
 * </pre>
 * {@code eventId} identifies THIS message: consumers de-duplicate on it. The
 * payload is owned by the producing service; consumers keep their own copy of
 * the payload record and ignore unknown properties.
 */
public record EventEnvelope<P>(UUID eventId, String type, int version, Instant occurredAt, P payload) {

    /** A new message: fresh UUID, occurredAt = now (UTC). */
    public static <P> EventEnvelope<P> of(String type, int version, P payload) {
        return new EventEnvelope<>(UUID.randomUUID(), type, version, Instant.now(), payload);
    }
}
