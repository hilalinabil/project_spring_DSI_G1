package com.ticketflow.messaging.kafka;

import com.ticketflow.messaging.MessagingProperties;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * Error handling shared by every @KafkaListener (Spring Boot plugs the
 * CommonErrorHandler bean into the listener container factory):
 * <ul>
 *   <li>a failing record is retried in place, with an exponential back-off
 *       (database briefly down, etc.); the partition waits, order is kept;</li>
 *   <li>after the last retry, or at once for an {@link InvalidMessageException}
 *       (it can never succeed), the record is copied to {@code <topic>.dlt} with
 *       Spring's exception headers, and the consumer moves on.</li>
 * </ul>
 * Dead letters are inspected and replayed by hand (see docs/kafka-cli.md).
 */
public final class DeadLetterErrorHandlerFactory {

    private static final Logger log = LoggerFactory.getLogger(DeadLetterErrorHandlerFactory.class);

    private DeadLetterErrorHandlerFactory() {
    }

    public static DefaultErrorHandler create(KafkaOperations<?, ?> template, MessagingProperties.Consumer properties) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(template, (record, exception) -> {
            log.error("Dead letter: topic={} partition={} offset={} key={} -> {}{}: {}", record.topic(),
                    record.partition(), record.offset(), record.key(), record.topic(),
                    properties.deadLetterSuffix(),
                    NestedExceptionUtils.getMostSpecificCause(exception).toString());
            // Negative partition: let Kafka choose (the DLT may have fewer partitions).
            return new TopicPartition(record.topic() + properties.deadLetterSuffix(), -1);
        });

        ExponentialBackOff backOff = new ExponentialBackOff(properties.initialBackoff().toMillis(),
                properties.multiplier());
        backOff.setMaxInterval(properties.maxBackoff().toMillis());
        backOff.setMaxAttempts(properties.maxRetries());

        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(InvalidMessageException.class);
        handler.setRetryListeners((record, ex, attempt) -> log.warn(
                "Listener failed (attempt {}/{}): topic={} partition={} offset={} key={}: {}", attempt,
                properties.maxRetries() + 1, record.topic(), record.partition(), record.offset(), record.key(),
                NestedExceptionUtils.getMostSpecificCause(ex).toString()));
        return handler;
    }
}
