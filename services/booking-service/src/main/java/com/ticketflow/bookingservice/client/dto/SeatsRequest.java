package com.ticketflow.bookingservice.client.dto;

/**
 * Body of event-service's POST /internal/events/{id}/reservations. The booking
 * id is the idempotency key: a retried request reserves the seats only once.
 */
public record SeatsRequest(Long bookingId, int quantity) {
}
