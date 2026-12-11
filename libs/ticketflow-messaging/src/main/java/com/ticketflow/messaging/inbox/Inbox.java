package com.ticketflow.messaging.inbox;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.UUID;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Durable de-duplication for Kafka consumers (at-least-once delivery):
 * <pre>
 * &#64;Transactional
 * void handle(EventEnvelope&lt;X&gt; message) {
 *     if (!inbox.firstDelivery("my-consumer", message.eventId())) return;  // duplicate
 *     ... business change ...
 * }
 * </pre>
 * MANDATORY transaction: the "processed" mark is committed together with the
 * business change, or not at all (then the redelivery is processed again).
 * Two copies of a message share a key, hence a partition, hence a listener
 * thread: they are never processed concurrently. If they ever were, the
 * primary key makes the second commit fail, and its retry sees the mark.
 */
public class Inbox {

    @PersistenceContext
    private EntityManager entityManager;

    /** @return true the first time this consumer sees this message id, false for a duplicate */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean firstDelivery(String consumer, UUID messageId) {
        if (entityManager.find(ProcessedMessage.class, ProcessedMessage.key(consumer, messageId)) != null) {
            return false;
        }
        entityManager.persist(new ProcessedMessage(consumer, messageId));
        return true;
    }
}
