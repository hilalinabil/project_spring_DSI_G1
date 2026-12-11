package com.ticketflow.bookingservice.service;

import com.ticketflow.bookingservice.config.BookingProperties;
import com.ticketflow.bookingservice.entity.Booking;
import com.ticketflow.bookingservice.entity.BookingStatus;
import com.ticketflow.bookingservice.entity.CancellationReason;
import com.ticketflow.bookingservice.exception.BookingNotFoundException;
import com.ticketflow.bookingservice.messaging.BookingEvents;
import com.ticketflow.bookingservice.messaging.BookingTopics;
import com.ticketflow.bookingservice.repository.BookingRepository;
import com.ticketflow.messaging.outbox.OutboxWriter;
import java.math.BigDecimal;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every state change of a booking, each in ONE short database transaction that
 * also writes the matching message to the outbox: the change and its message
 * are committed together or not at all. No remote call in here (a transaction
 * must not hold a connection while waiting on the network).
 */
@Component
@Transactional
public class BookingTransitions {

    private static final Logger log = LoggerFactory.getLogger(BookingTransitions.class);

    private final BookingRepository repository;
    private final OutboxWriter outbox;
    private final BookingTopics topics;
    private final BookingProperties properties;

    public BookingTransitions(BookingRepository repository, OutboxWriter outbox, BookingTopics topics,
                              BookingProperties properties) {
        this.repository = repository;
        this.outbox = outbox;
        this.topics = topics;
        this.properties = properties;
    }

    /** Step 1: the booking exists (RESERVING) before any seat is reserved: its id keys the reservation. */
    public Booking startReserving(Long customerId, Long eventId, int quantity, BigDecimal unitPrice) {
        return repository.save(new Booking(customerId, eventId, quantity, unitPrice));
    }

    /** Step 2: seats reserved -> PENDING_PAYMENT + BookingCreated. */
    public Booking awaitPayment(Long bookingId) {
        Booking booking = find(bookingId);
        booking.awaitPayment(Instant.now().plus(properties.paymentTimeout()));
        outbox.append(topics.bookingCreated(), booking.getId(), BookingEvents.created(booking));
        return booking;
    }

    /** -> CANCELLED + BookingCancelled (seats released by event-service, payment cancelled/refunded). */
    public Booking cancel(Long bookingId, CancellationReason reason) {
        Booking booking = find(bookingId);
        BookingStatus previous = booking.getStatus();
        booking.cancel(reason);
        outbox.append(topics.bookingCancelled(), booking.getId(), BookingEvents.cancelled(booking, previous));
        log.info("Booking {} cancelled ({}), was {}", bookingId, reason, previous);
        return booking;
    }

    /**
     * Payment received. Only a PENDING_PAYMENT booking is confirmed. A payment
     * for a booking cancelled in the meantime (it expired while the customer
     * was paying) is NOT an error: payment-service refunds it when it sees the
     * BookingCancelled. Unknown booking: an error (retried, then dead-lettered).
     *
     * @return true if the booking was confirmed by this call
     */
    public boolean confirmPaid(Long bookingId) {
        Booking booking = find(bookingId);
        if (booking.getStatus() != BookingStatus.PENDING_PAYMENT) {
            log.warn("Payment received for booking {} which is {}: not confirmed{}", bookingId,
                    booking.getStatus(), booking.getStatus() == BookingStatus.CANCELLED
                            ? " (payment-service refunds it on BookingCancelled)" : "");
            return false;
        }
        booking.confirm();
        outbox.append(topics.bookingConfirmed(), booking.getId(), BookingEvents.confirmed(booking));
        log.info("Booking {} confirmed (paid)", bookingId);
        return true;
    }

    private Booking find(Long id) {
        return repository.findById(id).orElseThrow(() -> new BookingNotFoundException(id));
    }
}
