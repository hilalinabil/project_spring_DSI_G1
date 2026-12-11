package com.ticketflow.messaging;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code ticketflow.messaging.*}. Every value has a default: a service only
 * sets what it wants to change.
 */
@ConfigurationProperties("ticketflow.messaging")
public record MessagingProperties(
        @DefaultValue Outbox outbox,
        @DefaultValue Consumer consumer) {

    /**
     * @param enabled      false: no relay (tests, or a service that only consumes)
     * @param batchSize    rows read (and locked) per transaction
     * @param sendTimeout  how long the relay waits for Kafka's ack of one row
     * @param retention    published rows are deleted after this delay
     */
    public record Outbox(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("100") int batchSize,
            @DefaultValue("10s") Duration sendTimeout,
            @DefaultValue("7d") Duration retention) {
    }

    /**
     * Retries of a failing listener before the record goes to {@code <topic>.dlt}.
     * Messages that can never succeed (unreadable JSON, invalid envelope) skip
     * the retries and go to the dead-letter topic at once.
     */
    public record Consumer(
            @DefaultValue("1s") Duration initialBackoff,
            @DefaultValue("2.0") double multiplier,
            @DefaultValue("30s") Duration maxBackoff,
            @DefaultValue("6") int maxRetries,
            @DefaultValue(".dlt") String deadLetterSuffix) {
    }
}
