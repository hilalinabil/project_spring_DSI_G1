package com.ticketflow.messaging.outbox;

import com.ticketflow.messaging.EventEnvelope;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Appends a message to the outbox. MANDATORY transaction: it must join the
 * caller's business transaction, otherwise the outbox gives no guarantee.
 * Nothing is sent here; {@link OutboxRelay} does that after the commit.
 */
public class OutboxWriter {

    @PersistenceContext
    private EntityManager entityManager;

    private final JsonMapper jsonMapper;

    public OutboxWriter(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    /**
     * @param topic    destination topic
     * @param key      Kafka key (e.g. the booking id: same key, same partition, ordered)
     * @param envelope the message; its eventId is the message id consumers de-duplicate on
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void append(String topic, Object key, EventEnvelope<?> envelope) {
        String json = jsonMapper.writeValueAsString(envelope);
        entityManager.persist(new OutboxEvent(envelope.eventId(), envelope.type(), topic, String.valueOf(key), json));
    }
}
