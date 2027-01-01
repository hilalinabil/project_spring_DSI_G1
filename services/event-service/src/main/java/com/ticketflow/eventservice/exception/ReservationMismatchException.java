package com.ticketflow.eventservice.exception;

/** A retried reservation that does not match the first one (same booking, other event or quantity): 409. */
public class ReservationMismatchException extends RuntimeException {

    public ReservationMismatchException(Long bookingId) {
        super("booking " + bookingId + " already holds a different reservation");
    }
}
