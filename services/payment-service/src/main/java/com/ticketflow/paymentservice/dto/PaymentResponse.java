package com.ticketflow.paymentservice.dto;

import com.ticketflow.paymentservice.entity.Payment;
import com.ticketflow.paymentservice.entity.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;

public record PaymentResponse(
        Long id,
        Long bookingId,
        Long customerId,
        BigDecimal amount,
        PaymentStatus status,
        String cardLast4,
        int failedAttempts,
        String lastFailureReason,
        Instant createdAt,
        Instant expiresAt,
        Instant paidAt) {

    public static PaymentResponse from(Payment p) {
        return new PaymentResponse(p.getId(), p.getBookingId(), p.getCustomerId(), p.getAmount(), p.getStatus(),
                p.getCardLast4(), p.getFailedAttempts(), p.getLastFailureReason(), p.getCreatedAt(),
                p.getExpiresAt(), p.getPaidAt());
    }
}
