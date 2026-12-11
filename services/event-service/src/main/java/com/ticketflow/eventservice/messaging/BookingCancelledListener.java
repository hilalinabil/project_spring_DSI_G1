package com.ticketflow.eventservice.messaging;

import com.ticketflow.eventservice.service.EventService;
import com.ticketflow.messaging.EventEnvelope;
import com.ticketflow.messaging.kafka.EnvelopeReader;
import com.ticketflow.messaging.kafka.InvalidMessageException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Gives back the seats of a cancelled booking (by the customer, expired, or
 * failed during its creation). No inbox needed: the release itself is
 * idempotent on the booking id (seat_reservations). Failures are retried, then
 * dead-lettered by the shared error handler.
 */
@Component
public class BookingCancelledListener {

    static final String TYPE = "BookingCancelled";

    /** event-service's own copy of the payload: only what it needs. */
    public record BookingCancelledPayload(Long bookingId, Long eventId) {
    }

    private final EventService eventService;
    private final EnvelopeReader reader;

    public BookingCancelledListener(EventService eventService, EnvelopeReader reader) {
        this.eventService = eventService;
        this.reader = reader;
    }

    @KafkaListener(topics = "${ticketflow.kafka.topics.booking-cancelled}", groupId = "event-service")
    public void onBookingCancelled(ConsumerRecord<String, String> record) {
        EventEnvelope<BookingCancelledPayload> message = reader.read(record.value(), TYPE, BookingCancelledPayload.class);
        BookingCancelledPayload payload = message.payload();
        if (payload.bookingId() == null || payload.eventId() == null) {
            throw new InvalidMessageException("bookingId and eventId are required");
        }
        eventService.releaseBooking(payload.bookingId(), payload.eventId());
    }
}
