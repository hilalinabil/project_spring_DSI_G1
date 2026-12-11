package com.ticketflow.ticketservice.exception;

public class TicketNotFoundException extends RuntimeException {

    public TicketNotFoundException(String code) {
        super("ticket not found: " + code);
    }
}
