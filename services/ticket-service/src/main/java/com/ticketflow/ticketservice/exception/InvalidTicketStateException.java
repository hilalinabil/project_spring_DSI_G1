package com.ticketflow.ticketservice.exception;

import com.ticketflow.ticketservice.entity.TicketStatus;

/** 409: the ticket was already used, or voided (booking cancelled). */
public class InvalidTicketStateException extends RuntimeException {

    public InvalidTicketStateException(String code, TicketStatus status) {
        super("ticket " + code + " is " + status + (status == TicketStatus.USED ? ": already checked in" : ": not valid"));
    }
}
