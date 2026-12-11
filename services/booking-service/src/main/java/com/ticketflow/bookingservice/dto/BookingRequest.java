package com.ticketflow.bookingservice.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Body of POST /api/bookings. The customer is the caller (from the JWT, via the
 * gateway); customerId is only read when an ADMIN books for someone else, and
 * ignored otherwise.
 */
public record BookingRequest(
        @Positive Long customerId,
        @NotNull @Positive Long eventId,
        @NotNull @Min(1) @Max(10) Integer quantity) {
}
