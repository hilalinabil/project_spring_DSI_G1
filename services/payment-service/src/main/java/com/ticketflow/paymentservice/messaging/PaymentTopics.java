package com.ticketflow.paymentservice.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code ticketflow.kafka.topics.*} (config repo). */
@ConfigurationProperties("ticketflow.kafka.topics")
public record PaymentTopics(String paymentSucceeded, String paymentFailed, String paymentRefunded) {
}
