package com.ticketflow.messaging;

import com.ticketflow.messaging.inbox.Inbox;
import com.ticketflow.messaging.kafka.DeadLetterErrorHandlerFactory;
import com.ticketflow.messaging.kafka.EnvelopeReader;
import com.ticketflow.messaging.outbox.OutboxRelay;
import com.ticketflow.messaging.outbox.OutboxWriter;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Wires the shared messaging plumbing into a service. {@code @AutoConfigurationPackage}
 * adds this package to the JPA entity scan: the outbox_events and
 * processed_messages tables live in each service's OWN database.
 */
@AutoConfiguration(afterName = {
        "org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration",
        "org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration"})
@AutoConfigurationPackage
@EnableScheduling
@EnableConfigurationProperties(MessagingProperties.class)
public class MessagingAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    OutboxWriter outboxWriter(JsonMapper jsonMapper) {
        return new OutboxWriter(jsonMapper);
    }

    @Bean
    @ConditionalOnMissingBean
    Inbox inbox() {
        return new Inbox();
    }

    @Bean
    @ConditionalOnMissingBean
    EnvelopeReader envelopeReader(JsonMapper jsonMapper) {
        return new EnvelopeReader(jsonMapper);
    }

    @Bean
    @ConditionalOnMissingBean(CommonErrorHandler.class)
    CommonErrorHandler kafkaDeadLetterErrorHandler(KafkaTemplate<?, ?> kafkaTemplate, MessagingProperties properties) {
        return DeadLetterErrorHandlerFactory.create(kafkaTemplate, properties.consumer());
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBooleanProperty(name = "ticketflow.messaging.outbox.enabled", matchIfMissing = true)
    OutboxRelay outboxRelay(KafkaTemplate<String, String> kafkaTemplate, PlatformTransactionManager transactionManager,
                            MessagingProperties properties) {
        return new OutboxRelay(kafkaTemplate, new TransactionTemplate(transactionManager), properties);
    }

    /** Only with actuator on the classpath. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.springframework.boot.health.contributor.HealthIndicator")
    @ConditionalOnBean(OutboxRelay.class)
    static class OutboxHealthConfiguration {

        /** DOWN would restart a container for a Kafka outage: report UP with the backlog as a detail. */
        @Bean
        HealthIndicator outboxHealthIndicator(OutboxRelay relay) {
            return () -> {
                try {
                    return Health.up().withDetail("pending", relay.pendingCount()).build();
                } catch (RuntimeException e) {
                    return Health.unknown().withDetail("error", e.getClass().getSimpleName()).build();
                }
            };
        }
    }
}
