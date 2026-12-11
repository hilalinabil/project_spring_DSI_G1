package com.ticketflow.notificationservice.messaging;

import com.ticketflow.messaging.EventEnvelope;
import com.ticketflow.messaging.kafka.EnvelopeReader;
import com.ticketflow.messaging.kafka.InvalidMessageException;
import com.ticketflow.notificationservice.entity.NotificationType;
import com.ticketflow.notificationservice.service.NotificationService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * One listener per topic, all in the consumer group "notification-service".
 * notification-service's own copy of the payloads: the union of the fields it
 * reads (unknown properties are ignored, missing ones are null).
 * Unreadable messages go to {@code <topic>.dlt}; failures are retried first.
 */
@Component
public class TicketflowListeners {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'")
            .withZone(ZoneOffset.UTC);

    public record Payload(Long bookingId, Long eventId, Long customerId, Integer quantity, BigDecimal totalPrice,
                          BigDecimal amount, Instant expiresAt, String reason, String previousStatus,
                          Integer failedAttempts) {
    }

    private final NotificationService notifications;
    private final EnvelopeReader reader;

    public TicketflowListeners(NotificationService notifications, EnvelopeReader reader) {
        this.notifications = notifications;
        this.reader = reader;
    }

    @KafkaListener(topics = "${ticketflow.kafka.topics.booking-created}", groupId = "notification-service",
            concurrency = "3")
    public void onBookingCreated(ConsumerRecord<String, String> record) {
        EventEnvelope<Payload> m = read(record, "BookingCreated");
        Payload p = m.payload();
        notifications.notify(m, p.customerId(), p.bookingId(), NotificationType.BOOKING_CREATED,
                "Booking #%d received: %d seat(s), %s to pay%s.".formatted(p.bookingId(), p.quantity(),
                        p.totalPrice(), p.expiresAt() == null ? "" : " before " + TIME.format(p.expiresAt())));
    }

    @KafkaListener(topics = "${ticketflow.kafka.topics.booking-confirmed}", groupId = "notification-service")
    public void onBookingConfirmed(ConsumerRecord<String, String> record) {
        EventEnvelope<Payload> m = read(record, "BookingConfirmed");
        Payload p = m.payload();
        notifications.notify(m, p.customerId(), p.bookingId(), NotificationType.BOOKING_CONFIRMED,
                "Booking #%d confirmed: payment of %s received, your %d ticket(s) are ready.".formatted(
                        p.bookingId(), p.totalPrice(), p.quantity()));
    }

    @KafkaListener(topics = "${ticketflow.kafka.topics.booking-cancelled}", groupId = "notification-service")
    public void onBookingCancelled(ConsumerRecord<String, String> record) {
        EventEnvelope<Payload> m = read(record, "BookingCancelled");
        Payload p = m.payload();
        String why = switch (p.reason() == null ? "" : p.reason()) {
            case "CUSTOMER" -> "at your request";
            case "PAYMENT_TIMEOUT" -> "because it was not paid in time";
            default -> null;
        };
        if (why == null) {
            // RESERVATION_REFUSED / RESERVATION_FAILED: the customer already got
            // the error when booking; there is nothing to tell them.
            notifications.skip(m, "cancelled during creation (" + p.reason() + ")");
            return;
        }
        boolean refund = "CONFIRMED".equals(p.previousStatus());
        notifications.notify(m, p.customerId(), p.bookingId(), NotificationType.BOOKING_CANCELLED,
                "Booking #%d cancelled %s.%s".formatted(p.bookingId(), why,
                        refund ? " " + p.totalPrice() + " will be refunded." : ""));
    }

    @KafkaListener(topics = "${ticketflow.kafka.topics.payment-failed}", groupId = "notification-service")
    public void onPaymentFailed(ConsumerRecord<String, String> record) {
        EventEnvelope<Payload> m = read(record, "PaymentFailed");
        Payload p = m.payload();
        notifications.notify(m, p.customerId(), p.bookingId(), NotificationType.PAYMENT_FAILED,
                "Payment for booking #%d declined (%s). You can try again with another card.".formatted(
                        p.bookingId(), p.reason()));
    }

    @KafkaListener(topics = "${ticketflow.kafka.topics.payment-refunded}", groupId = "notification-service")
    public void onPaymentRefunded(ConsumerRecord<String, String> record) {
        EventEnvelope<Payload> m = read(record, "PaymentRefunded");
        Payload p = m.payload();
        notifications.notify(m, p.customerId(), p.bookingId(), NotificationType.PAYMENT_REFUNDED,
                "%s refunded for booking #%d.".formatted(p.amount(), p.bookingId()));
    }

    private EventEnvelope<Payload> read(ConsumerRecord<String, String> record, String type) {
        EventEnvelope<Payload> message = reader.read(record.value(), type, Payload.class);
        if (message.payload().customerId() == null || message.payload().bookingId() == null) {
            throw new InvalidMessageException("customerId and bookingId are required");
        }
        return message;
    }
}
