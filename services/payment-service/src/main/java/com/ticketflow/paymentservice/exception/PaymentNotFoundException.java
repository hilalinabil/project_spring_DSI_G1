package com.ticketflow.paymentservice.exception;

/** 404: no payment for this booking (unknown booking, or BookingCreated not received yet). */
public class PaymentNotFoundException extends RuntimeException {

    public PaymentNotFoundException(Long bookingId) {
        super("no payment for booking " + bookingId
                + " (a new booking takes a few seconds to reach the payment service)");
    }
}
