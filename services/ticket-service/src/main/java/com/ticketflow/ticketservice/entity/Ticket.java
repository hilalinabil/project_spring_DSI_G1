package com.ticketflow.ticketservice.entity;

import com.ticketflow.ticketservice.exception.InvalidTicketStateException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * One ticket per booked seat. The code is what the venue scans (QR code): random,
 * unguessable, unique. (bookingId, seatIndex) is unique: issuing the tickets of a
 * booking twice (redelivered BookingConfirmed) is impossible.
 */
@Entity
@Table(name = "tickets",
        uniqueConstraints = @UniqueConstraint(name = "uk_tickets_booking_seat", columnNames = {"bookingId", "seatIndex"}),
        indexes = {
                @Index(name = "idx_tickets_booking_id", columnList = "bookingId"),
                @Index(name = "idx_tickets_customer_id", columnList = "customerId")})
public class Ticket {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false, unique = true, length = 32)
    private String code;

    @Column(nullable = false, updatable = false)
    private Long bookingId;

    @Column(nullable = false, updatable = false)
    private Long eventId;

    @Column(nullable = false, updatable = false)
    private Long customerId;

    /** 1..quantity within the booking. */
    @Column(nullable = false, updatable = false)
    private int seatIndex;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private TicketStatus status;

    @Column(nullable = false, updatable = false)
    private Instant issuedAt;

    private Instant usedAt;

    private Instant voidedAt;

    @Version
    private Long version;

    protected Ticket() {
        // required by JPA
    }

    public Ticket(String code, Long bookingId, Long eventId, Long customerId, int seatIndex) {
        this.code = code;
        this.bookingId = bookingId;
        this.eventId = eventId;
        this.customerId = customerId;
        this.seatIndex = seatIndex;
        this.status = TicketStatus.VALID;
        this.issuedAt = Instant.now();
    }

    /** At the venue's door. A ticket gets in once. */
    public void checkIn() {
        if (status != TicketStatus.VALID) {
            throw new InvalidTicketStateException(code, status);
        }
        status = TicketStatus.USED;
        usedAt = Instant.now();
    }

    /** @return true if this call voided it */
    public boolean voidIt() {
        if (status != TicketStatus.VALID) {
            return false;
        }
        status = TicketStatus.VOID;
        voidedAt = Instant.now();
        return true;
    }

    public Long getId() { return id; }
    public String getCode() { return code; }
    public Long getBookingId() { return bookingId; }
    public Long getEventId() { return eventId; }
    public Long getCustomerId() { return customerId; }
    public int getSeatIndex() { return seatIndex; }
    public TicketStatus getStatus() { return status; }
    public Instant getIssuedAt() { return issuedAt; }
    public Instant getUsedAt() { return usedAt; }
    public Instant getVoidedAt() { return voidedAt; }
}
