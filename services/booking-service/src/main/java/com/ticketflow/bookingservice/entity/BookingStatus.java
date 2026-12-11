package com.ticketflow.bookingservice.entity;

/**
 * <pre>
 * RESERVING ──seats reserved──▶ PENDING_PAYMENT ──PaymentSucceeded──▶ CONFIRMED
 *     │                               │                                  │
 *     └──reservation refused/failed───┴──expired / cancelled by customer─┴──▶ CANCELLED
 * </pre>
 * RESERVING is internal and short (the seat reservation call): a booking stuck
 * in it (crash, database down) is cancelled by the expiry job, which releases
 * any seats event-service might hold for it.
 */
public enum BookingStatus {
    RESERVING,
    PENDING_PAYMENT,
    CONFIRMED,
    CANCELLED
}
