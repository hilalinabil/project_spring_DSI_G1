package com.ticketflow.paymentservice.exception;

import com.ticketflow.paymentservice.entity.PaymentStatus;

/** 409: the payment of this booking is not PENDING any more. */
public class InvalidPaymentStateException extends RuntimeException {

    public InvalidPaymentStateException(Long bookingId, PaymentStatus status, String action) {
        super("payment of booking " + bookingId + " is " + status + ", it cannot be " + action);
    }

    private InvalidPaymentStateException(String message) {
        super(message);
    }

    /** The booking's payment deadline has passed: it is about to be cancelled. */
    public static InvalidPaymentStateException windowClosed(Long bookingId) {
        return new InvalidPaymentStateException("the payment window of booking " + bookingId
                + " has closed: the booking is being cancelled");
    }
}
