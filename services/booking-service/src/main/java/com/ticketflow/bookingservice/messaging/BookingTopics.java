package com.ticketflow.bookingservice.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code ticketflow.kafka.topics.*}: topic names come from the config repo. */
@ConfigurationProperties("ticketflow.kafka.topics")
public record BookingTopics(String bookingCreated, String bookingConfirmed, String bookingCancelled,
                            String paymentSucceeded) {
}
