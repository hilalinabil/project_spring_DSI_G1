package com.ticketflow.ticketservice.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * What ticket-service knows about a booking. BookingConfirmed and
 * BookingCancelled come from DIFFERENT topics, so they can arrive in any order
 * and be processed at the same time by two listener threads. Both handlers
 * first lock this row (SELECT ... FOR UPDATE, or INSERT guarded by the primary
 * key): they are serialized, and a cancellation always wins, even if it arrives
 * first.
 */
@Entity
@Table(name = "booking_records")
public class BookingRecord {

    @Id
    private Long bookingId;

    private boolean ticketsIssued;

    private boolean cancelled;

    private Instant updatedAt;

    protected BookingRecord() {
        // required by JPA
    }

    public BookingRecord(Long bookingId) {
        this.bookingId = bookingId;
        this.updatedAt = Instant.now();
    }

    public void markIssued() {
        ticketsIssued = true;
        updatedAt = Instant.now();
    }

    public void markCancelled() {
        cancelled = true;
        updatedAt = Instant.now();
    }

    public Long getBookingId() { return bookingId; }
    public boolean isTicketsIssued() { return ticketsIssued; }
    public boolean isCancelled() { return cancelled; }
    public Instant getUpdatedAt() { return updatedAt; }
}
