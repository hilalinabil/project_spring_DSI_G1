package com.ticketflow.bookingservice.exception;

import com.ticketflow.bookingservice.entity.BookingStatus;

/** A transition the booking's current status does not allow (409). */
public class InvalidBookingStateException extends RuntimeException {

    public InvalidBookingStateException(Long id, BookingStatus current, String action) {
        super("booking " + id + " is " + current + ", it cannot be " + action);
    }
}
