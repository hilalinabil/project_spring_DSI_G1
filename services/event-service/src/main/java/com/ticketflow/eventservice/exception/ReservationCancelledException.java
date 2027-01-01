package com.ticketflow.eventservice.exception;

/** The booking was cancelled (its seats released) before its reservation arrived (409). */
public class ReservationCancelledException extends RuntimeException {

    public ReservationCancelledException(Long bookingId) {
        super("booking " + bookingId + " was cancelled, its seats cannot be reserved any more");
    }
}
