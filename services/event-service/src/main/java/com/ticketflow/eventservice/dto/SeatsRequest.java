package com.ticketflow.eventservice.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Body of POST /internal/events/{id}/reservations. The booking id is the
 * idempotency key: sending the same request twice reserves the seats once.
 */
public record SeatsRequest(
        @NotNull @Min(1) Long bookingId,
        @NotNull @Min(1) @Max(100_000) Integer quantity) {
}
