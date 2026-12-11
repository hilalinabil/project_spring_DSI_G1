package com.ticketflow.paymentservice.exception;

/** 402: the (simulated) bank declined the card. The payment stays PENDING: retry with another card. */
public class PaymentDeclinedException extends RuntimeException {

    public PaymentDeclinedException(Long bookingId, String reason) {
        super("payment of booking " + bookingId + " declined: " + reason);
    }
}
