package com.ticketflow.paymentservice.messaging;

import com.ticketflow.messaging.EventEnvelope;
import com.ticketflow.paymentservice.entity.Payment;
import java.math.BigDecimal;

/**
 * The messages payment-service publishes (key = bookingId). No card data.
 * <pre>
 * PaymentSucceeded ticketflow.payment.succeeded  booking-service confirms the booking
 * PaymentFailed    ticketflow.payment.failed     card declined; the booking stays payable until it expires
 * PaymentRefunded  ticketflow.payment.refunded   a paid booking was cancelled
 * </pre>
 */
public final class PaymentEvents {

    public static final String SUCCEEDED = "PaymentSucceeded";
    public static final String FAILED = "PaymentFailed";
    public static final String REFUNDED = "PaymentRefunded";
    public static final int VERSION = 1;

    private PaymentEvents() {
    }

    public record PaymentSucceededPayload(Long paymentId, Long bookingId, Long customerId, BigDecimal amount) {
    }

    public record PaymentFailedPayload(Long paymentId, Long bookingId, Long customerId, BigDecimal amount,
                                       String reason, int failedAttempts) {
    }

    public record PaymentRefundedPayload(Long paymentId, Long bookingId, Long customerId, BigDecimal amount) {
    }

    public static EventEnvelope<PaymentSucceededPayload> succeeded(Payment p) {
        return EventEnvelope.of(SUCCEEDED, VERSION,
                new PaymentSucceededPayload(p.getId(), p.getBookingId(), p.getCustomerId(), p.getAmount()));
    }

    public static EventEnvelope<PaymentFailedPayload> failed(Payment p) {
        return EventEnvelope.of(FAILED, VERSION, new PaymentFailedPayload(p.getId(), p.getBookingId(),
                p.getCustomerId(), p.getAmount(), p.getLastFailureReason(), p.getFailedAttempts()));
    }

    public static EventEnvelope<PaymentRefundedPayload> refunded(Payment p) {
        return EventEnvelope.of(REFUNDED, VERSION,
                new PaymentRefundedPayload(p.getId(), p.getBookingId(), p.getCustomerId(), p.getAmount()));
    }
}
