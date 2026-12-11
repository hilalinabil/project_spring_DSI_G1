package com.ticketflow.messaging.kafka;

import com.ticketflow.messaging.EventEnvelope;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;

/**
 * Parses a JSON message value into an {@link EventEnvelope} of the consumer's
 * own payload record. Unknown properties are ignored (Spring Boot's JsonMapper
 * default), so producers can add fields without breaking consumers.
 */
public class EnvelopeReader {

    private final JsonMapper jsonMapper;

    public EnvelopeReader(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    /**
     * @param expectedType the envelope's {@code type} (e.g. "BookingCreated"), checked
     * @throws InvalidMessageException unreadable JSON, wrong type, missing eventId or payload
     */
    public <P> EventEnvelope<P> read(String json, String expectedType, Class<P> payloadClass) {
        if (json == null) {
            throw new InvalidMessageException("empty message (null value)");
        }
        JavaType javaType = jsonMapper.getTypeFactory().constructParametricType(EventEnvelope.class, payloadClass);
        EventEnvelope<P> envelope;
        try {
            envelope = jsonMapper.readValue(json, javaType);
        } catch (JacksonException e) {
            throw new InvalidMessageException("unreadable message: " + e.getOriginalMessage(), e);
        }
        if (envelope == null || envelope.eventId() == null || envelope.payload() == null) {
            throw new InvalidMessageException("invalid envelope: eventId and payload are required");
        }
        if (!expectedType.equals(envelope.type())) {
            throw new InvalidMessageException("unexpected type " + envelope.type() + ", expected " + expectedType);
        }
        return envelope;
    }
}
