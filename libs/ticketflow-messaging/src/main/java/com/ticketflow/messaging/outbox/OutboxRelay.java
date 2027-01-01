package com.ticketflow.messaging.outbox;

import com.ticketflow.messaging.MessagingProperties;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publishes the outbox to Kafka, in id order, then marks the rows published.
 * <p>
 * Delivery is AT LEAST ONCE: a crash between Kafka's ack and the commit of
 * "published" re-sends the row on the next run, with the same message id, so
 * consumers de-duplicate (see {@code Inbox}).
 * <p>
 * Rows are locked with SELECT ... FOR UPDATE SKIP LOCKED: several instances of
 * a service can run the relay without sending the same row twice at the same
 * time. On the first failure the batch stops (later rows would overtake it and
 * break the per-key order); the next run retries.
 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    /** Hibernate's "skip locked" lock timeout. */
    private static final int SKIP_LOCKED = -2;

    @PersistenceContext
    private EntityManager entityManager;

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final TransactionTemplate transactionTemplate;
    private final MessagingProperties.Outbox properties;

    private volatile boolean failing;

    public OutboxRelay(KafkaTemplate<String, String> kafkaTemplate, TransactionTemplate transactionTemplate,
                       MessagingProperties properties) {
        this.kafkaTemplate = kafkaTemplate;
        this.transactionTemplate = transactionTemplate;
        this.properties = properties.outbox();
    }

    @Scheduled(initialDelayString = "${ticketflow.messaging.outbox.initial-delay:5s}",
            fixedDelayString = "${ticketflow.messaging.outbox.interval:1s}")
    public void scheduledRun() {
        try {
            relay();
        } catch (RuntimeException e) {
            // Database down, etc.: never kill the scheduler thread, retry next run.
            log.warn("Outbox relay run failed: {}", NestedExceptionUtils.getMostSpecificCause(e).toString());
        }
    }

    /** Publishes until the outbox is empty or a send fails. @return rows published */
    public int relay() {
        int total = 0;
        while (true) {
            Batch batch = transactionTemplate.execute(status -> publishBatch());
            total += batch.published();
            if (batch.stopped() || batch.read() < properties.batchSize()) {
                return total;
            }
        }
    }

    private Batch publishBatch() {
        List<OutboxEvent> rows = entityManager.createQuery(
                        "select o from OutboxEvent o where o.publishedAt is null order by o.id", OutboxEvent.class)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .setHint("jakarta.persistence.lock.timeout", SKIP_LOCKED)
                .setMaxResults(properties.batchSize())
                .getResultList();
        int published = 0;
        for (OutboxEvent row : rows) {
            try {
                var result = kafkaTemplate.send(row.getTopic(), row.getMessageKey(), row.getPayload())
                        .get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
                row.markPublished();
                published++;
                log.info("{} published: messageId={} key={} topic={} partition={} offset={}", row.getType(),
                        row.getMessageId(), row.getMessageKey(), row.getTopic(),
                        result.getRecordMetadata().partition(), result.getRecordMetadata().offset());
                if (failing) {
                    failing = false;
                    log.info("Outbox relay recovered: Kafka reachable again");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                row.markFailed("interrupted");
                return new Batch(rows.size(), published, true);
            } catch (Exception e) {
                String error = NestedExceptionUtils.getMostSpecificCause(e).toString();
                row.markFailed(error);
                // Log the first failure loudly, then quietly until it recovers.
                if (!failing) {
                    failing = true;
                    log.error("Outbox relay: {} NOT published yet (kept, retried every run): messageId={} "
                            + "topic={}: {}", row.getType(), row.getMessageId(), row.getTopic(), error);
                } else {
                    log.debug("Outbox relay still failing: messageId={} attempts={}: {}", row.getMessageId(),
                            row.getAttempts(), error);
                }
                return new Batch(rows.size(), published, true);
            }
        }
        return new Batch(rows.size(), published, false);
    }

    /** Deletes published rows older than the retention (kept a while for diagnosis). */
    @Scheduled(cron = "${ticketflow.messaging.outbox.cleanup-cron:0 30 3 * * *}")
    public void cleanUp() {
        Instant before = Instant.now().minus(properties.retention());
        Integer deleted = transactionTemplate.execute(status -> entityManager.createQuery(
                        "delete from OutboxEvent o where o.publishedAt is not null and o.publishedAt < :before")
                .setParameter("before", before)
                .executeUpdate());
        if (deleted != null && deleted > 0) {
            log.info("Outbox clean-up: {} published row(s) older than {} deleted", deleted, properties.retention());
        }
    }

    /** Rows not published yet (exposed on the health endpoint). */
    public long pendingCount() {
        return entityManager.createQuery(
                "select count(o) from OutboxEvent o where o.publishedAt is null", Long.class).getSingleResult();
    }

    private record Batch(int read, int published, boolean stopped) {
    }
}
