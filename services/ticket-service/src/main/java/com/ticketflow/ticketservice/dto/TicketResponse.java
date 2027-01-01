package com.ticketflow.ticketservice.dto;

import com.ticketflow.ticketservice.entity.Ticket;
import com.ticketflow.ticketservice.entity.TicketStatus;
import java.time.Instant;

public record TicketResponse(
        Long id,
        String code,
        Long bookingId,
        Long eventId,
        Long customerId,
        int seatIndex,
        TicketStatus status,
        Instant issuedAt,
        Instant usedAt) {

    public static TicketResponse from(Ticket t) {
        return new TicketResponse(t.getId(), t.getCode(), t.getBookingId(), t.getEventId(), t.getCustomerId(),
                t.getSeatIndex(), t.getStatus(), t.getIssuedAt(), t.getUsedAt());
    }
}
