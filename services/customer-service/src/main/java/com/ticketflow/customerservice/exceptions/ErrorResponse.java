package com.ticketflow.customerservice.exceptions;

import java.time.Instant;

/** Every error body: no stack traces, no internal details. Same shape in every TicketFlow service. */
public record ErrorResponse(
        int status,
        String error,
        String message,
        String path,
        Instant timestamp) {
}
