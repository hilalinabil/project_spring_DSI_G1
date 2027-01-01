package com.ticketflow.paymentservice.messaging;

import com.ticketflow.messaging.EventEnvelope;
import com.ticketflow.messaging.kafka.EnvelopeReader;
import com.ticketflow.messaging.kafka.InvalidMessageException;
import com.ticketflow.paymentservice.service.PaymentService;
import java.math.BigDecimal;
import java.time.Instant;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * booking-service's messages, as payment-service sees them (its own copy of
 * the payloads). Both handlers are idempotent; failures are retried, then
 * dead-lettered (shared error handler).
 */
@Component
public class BookingListeners {

    public record BookingCreatedPayload(Long bookingId, Long customerId, BigDecimal totalPrice, Instant expiresAt) {
    }

    public record BookingCancelledPayload(Long bookingId, Long customerId, BigDecimal totalPrice) {
    }

    private final PaymentService payments;
    private final EnvelopeReader reader;

    public BookingListeners(PaymentService payments, EnvelopeReader reader) {
        this.payments = payments;
        this.reader = reader;
    }

    @KafkaListener(topics = "${ticketflow.kafka.topics.booking-created}", groupId = "payment-service")
    public void onBookingCreated(ConsumerRecord<String, String> record) {
        BookingCreatedPayload p = reader.read(record.value(), "BookingCreated", BookingCreatedPayload.class).payload();
        if (p.bookingId() == null || p.customerId() == null || p.totalPrice() == null) {
            throw new InvalidMessageException("bookingId, customerId and totalPrice are required");
        }
        payments.openForBooking(p.bookingId(), p.customerId(), p.totalPrice(), p.expiresAt());
    }

    @KafkaListener(topics = "${ticketflow.kafka.topics.booking-cancelled}", groupId = "payment-service")
    public void onBookingCancelled(ConsumerRecord<String, String> record) {
        EventEnvelope<BookingCancelledPayload> message = reader.read(record.value(), "BookingCancelled",
                BookingCancelledPayload.class);
        BookingCancelledPayload p = message.payload();
        if (p.bookingId() == null || p.customerId() == null || p.totalPrice() == null) {
            throw new InvalidMessageException("bookingId, customerId and totalPrice are required");
        }
        payments.onBookingCancelled(p.bookingId(), p.customerId(), p.totalPrice());
    }
}
