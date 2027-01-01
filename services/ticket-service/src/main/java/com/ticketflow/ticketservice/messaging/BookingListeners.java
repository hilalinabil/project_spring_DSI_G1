package com.ticketflow.ticketservice.messaging;

import com.ticketflow.messaging.kafka.EnvelopeReader;
import com.ticketflow.messaging.kafka.InvalidMessageException;
import com.ticketflow.ticketservice.service.TicketService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Confirmed booking -> tickets; cancelled booking -> tickets voided. Both are
 * idempotent and serialized per booking (see BookingRecord), so a cancellation
 * that overtakes the confirmation still wins. Failures are retried, then
 * dead-lettered (shared error handler).
 */
@Component
public class BookingListeners {

    public record BookingConfirmedPayload(Long bookingId, Long eventId, Long customerId, Integer quantity) {
    }

    public record BookingCancelledPayload(Long bookingId) {
    }

    private final TicketService tickets;
    private final EnvelopeReader reader;

    public BookingListeners(TicketService tickets, EnvelopeReader reader) {
        this.tickets = tickets;
        this.reader = reader;
    }

    @KafkaListener(topics = "${ticketflow.kafka.topics.booking-confirmed}", groupId = "ticket-service")
    public void onBookingConfirmed(ConsumerRecord<String, String> record) {
        BookingConfirmedPayload p = reader.read(record.value(), "BookingConfirmed", BookingConfirmedPayload.class)
                .payload();
        if (p.bookingId() == null || p.eventId() == null || p.customerId() == null || p.quantity() == null
                || p.quantity() < 1) {
            throw new InvalidMessageException("bookingId, eventId, customerId and quantity >= 1 are required");
        }
        tickets.issueForBooking(p.bookingId(), p.eventId(), p.customerId(), p.quantity());
    }

    @KafkaListener(topics = "${ticketflow.kafka.topics.booking-cancelled}", groupId = "ticket-service")
    public void onBookingCancelled(ConsumerRecord<String, String> record) {
        BookingCancelledPayload p = reader.read(record.value(), "BookingCancelled", BookingCancelledPayload.class)
                .payload();
        if (p.bookingId() == null) {
            throw new InvalidMessageException("bookingId is required");
        }
        tickets.voidBooking(p.bookingId());
    }
}
