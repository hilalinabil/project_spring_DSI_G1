package com.ticketflow.eventservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * The seats held for ONE booking. The booking id is the primary key: it is the
 * idempotency key of the reservation (a retried reservation finds its row and
 * changes nothing) and of the release (seats go back at most once).
 * <p>
 * A release for a booking that has no reservation yet stores a RELEASED
 * tombstone (quantity 0): if the reservation request arrives late (it timed
 * out on booking-service's side, which then cancelled the booking), it is
 * refused instead of holding seats for a cancelled booking.
 */
@Entity
@Table(name = "seat_reservations")
public class SeatReservation {

    public enum Status { RESERVED, RELEASED }

    @Id
    private Long bookingId;

    @Column(nullable = false, updatable = false)
    private Long eventId;

    @Column(nullable = false, updatable = false)
    private int quantity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant releasedAt;

    protected SeatReservation() {
        // required by JPA
    }

    private SeatReservation(Long bookingId, Long eventId, int quantity, Status status) {
        this.bookingId = bookingId;
        this.eventId = eventId;
        this.quantity = quantity;
        this.status = status;
        this.createdAt = Instant.now();
        this.releasedAt = status == Status.RELEASED ? createdAt : null;
    }

    public static SeatReservation reserved(Long bookingId, Long eventId, int quantity) {
        return new SeatReservation(bookingId, eventId, quantity, Status.RESERVED);
    }

    public static SeatReservation releasedBeforeReservation(Long bookingId, Long eventId) {
        return new SeatReservation(bookingId, eventId, 0, Status.RELEASED);
    }

    public void release() {
        this.status = Status.RELEASED;
        this.releasedAt = Instant.now();
    }

    public boolean isReserved() {
        return status == Status.RESERVED;
    }

    public Long getBookingId() { return bookingId; }
    public Long getEventId() { return eventId; }
    public int getQuantity() { return quantity; }
    public Status getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getReleasedAt() { return releasedAt; }
}
