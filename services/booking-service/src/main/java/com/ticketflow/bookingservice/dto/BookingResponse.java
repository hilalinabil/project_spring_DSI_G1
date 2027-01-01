package com.ticketflow.bookingservice.dto;

import com.ticketflow.bookingservice.entity.BookingStatus;
import com.ticketflow.bookingservice.entity.CancellationReason;
import java.math.BigDecimal;
import java.time.Instant;

public record BookingResponse(
        Long id,
        Long customerId,
        Long eventId,
        int quantity,
        BigDecimal unitPrice,
        BigDecimal totalPrice,
        BookingStatus status,
        CancellationReason cancellationReason,
        Instant createdAt,
        Instant expiresAt) {
}
