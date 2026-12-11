package com.ticketflow.paymentservice.entity;

/**
 * <pre>
 * PENDING ──pay (card accepted)──▶ SUCCEEDED ──BookingCancelled──▶ REFUNDED
 *    │  ▲
 *    │  └── pay (card declined): stays PENDING, PaymentFailed, the customer may retry
 *    └──BookingCancelled──▶ CANCELLED
 * </pre>
 */
public enum PaymentStatus {
    PENDING,
    SUCCEEDED,
    CANCELLED,
    REFUNDED
}
