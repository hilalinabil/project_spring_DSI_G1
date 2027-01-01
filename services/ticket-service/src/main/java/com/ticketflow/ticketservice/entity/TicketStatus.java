package com.ticketflow.ticketservice.entity;

/** VALID -> USED (checked in at the venue) or VOID (booking cancelled). */
public enum TicketStatus {
    VALID,
    USED,
    VOID
}
