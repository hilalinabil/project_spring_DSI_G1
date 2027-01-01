package com.ticketflow.bookingservice.entity;

/** Why a booking ended up CANCELLED (published in BookingCancelled). */
public enum CancellationReason {
    /** The customer cancelled it. */
    CUSTOMER,
    /** Not paid before expiresAt. */
    PAYMENT_TIMEOUT,
    /** event-service refused the reservation (not enough seats, event closed or unknown). */
    RESERVATION_REFUSED,
    /** The reservation's outcome is unknown (timeout, service down): seats, if any, are released. */
    RESERVATION_FAILED;

    /** The booking was never offered to the customer: nobody needs to be told about it. */
    public boolean duringCreation() {
        return this == RESERVATION_REFUSED || this == RESERVATION_FAILED;
    }
}
