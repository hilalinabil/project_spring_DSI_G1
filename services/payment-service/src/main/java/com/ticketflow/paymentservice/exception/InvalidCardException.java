package com.ticketflow.paymentservice.exception;

/** 400: malformed card data (e.g. Luhn check failed). Not a decline: nothing is recorded. */
public class InvalidCardException extends RuntimeException {

    public InvalidCardException(String message) {
        super(message);
    }
}
