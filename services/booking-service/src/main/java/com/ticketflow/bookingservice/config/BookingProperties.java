package com.ticketflow.bookingservice.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code ticketflow.booking.*}
 *
 * @param paymentTimeout   how long seats are held for an unpaid booking
 * @param reservingTimeout a booking still RESERVING after this is considered stuck and cancelled
 * @param remoteAttempts   attempts per remote call (1 = no retry). Only idempotent calls are
 *                         retried (GETs, and the reservation, keyed by booking id), only on
 *                         technical failures, never when the circuit is open
 * @param retryBackoff     pause between two attempts
 */
@ConfigurationProperties("ticketflow.booking")
public record BookingProperties(
        @DefaultValue("15m") Duration paymentTimeout,
        // payment-service refuses payments after the deadline; the expiry job waits
        // this much longer, so a payment accepted just before it is confirmed, not refunded.
        @DefaultValue("2m") Duration expiryGrace,
        @DefaultValue("2m") Duration reservingTimeout,
        @DefaultValue("2") int remoteAttempts,
        @DefaultValue("300ms") Duration retryBackoff) {
}
