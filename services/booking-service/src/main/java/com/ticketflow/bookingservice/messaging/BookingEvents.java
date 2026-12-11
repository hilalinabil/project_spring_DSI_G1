package com.ticketflow.bookingservice.messaging;

import com.ticketflow.bookingservice.entity.Booking;
import com.ticketflow.bookingservice.entity.BookingStatus;
import com.ticketflow.messaging.EventEnvelope;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * The messages booking-service publishes (contract owned by booking-service).
 * Key = bookingId: all messages of one booking land on the same partition, in
 * order. No personal data: ids and amounts only.
 * <pre>
 * BookingCreated   ticketflow.booking.created    PENDING_PAYMENT, waiting for payment until expiresAt
 * BookingConfirmed ticketflow.booking.confirmed  paid
 * BookingCancelled ticketflow.booking.cancelled  seats must be released (event-service),
 *                                                payment cancelled or refunded (payment-service),
 *                                                tickets voided (ticket-service)
 * </pre>
 */
public final class BookingEvents {

    public static final String CREATED = "BookingCreated";
    public static final String CONFIRMED = "BookingConfirmed";
    public static final String CANCELLED = "BookingCancelled";
    public static final int VERSION = 1;

    private BookingEvents() {
    }

    public record BookingCreatedPayload(Long bookingId, Long eventId, Long customerId, int quantity,
                                        BigDecimal totalPrice, Instant expiresAt) {
    }

    public record BookingConfirmedPayload(Long bookingId, Long eventId, Long customerId, int quantity,
                                          BigDecimal totalPrice) {
    }

    /**
     * @param reason         CUSTOMER, PAYMENT_TIMEOUT, RESERVATION_REFUSED, RESERVATION_FAILED
     * @param previousStatus RESERVING, PENDING_PAYMENT or CONFIRMED (CONFIRMED: refund needed)
     */
    public record BookingCancelledPayload(Long bookingId, Long eventId, Long customerId, int quantity,
                                          BigDecimal totalPrice, String reason, String previousStatus) {
    }

    public static EventEnvelope<BookingCreatedPayload> created(Booking b) {
        return EventEnvelope.of(CREATED, VERSION, new BookingCreatedPayload(b.getId(), b.getEventId(),
                b.getCustomerId(), b.getQuantity(), b.getTotalPrice(), b.getExpiresAt()));
    }

    public static EventEnvelope<BookingConfirmedPayload> confirmed(Booking b) {
        return EventEnvelope.of(CONFIRMED, VERSION, new BookingConfirmedPayload(b.getId(), b.getEventId(),
                b.getCustomerId(), b.getQuantity(), b.getTotalPrice()));
    }

    public static EventEnvelope<BookingCancelledPayload> cancelled(Booking b, BookingStatus previousStatus) {
        return EventEnvelope.of(CANCELLED, VERSION, new BookingCancelledPayload(b.getId(), b.getEventId(),
                b.getCustomerId(), b.getQuantity(), b.getTotalPrice(), b.getCancellationReason().name(),
                previousStatus.name()));
    }
}
