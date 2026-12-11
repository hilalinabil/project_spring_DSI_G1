package com.ticketflow.bookingservice.messaging;

import com.ticketflow.bookingservice.service.BookingTransitions;
import com.ticketflow.messaging.EventEnvelope;
import com.ticketflow.messaging.inbox.Inbox;
import com.ticketflow.messaging.kafka.EnvelopeReader;
import com.ticketflow.messaging.kafka.InvalidMessageException;
import java.math.BigDecimal;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * PaymentSucceeded -> the booking is CONFIRMED (and BookingConfirmed goes to
 * the outbox), in ONE transaction with the inbox mark: a redelivered payment
 * message is skipped. Failures are retried, then dead-lettered.
 */
@Component
public class PaymentSucceededListener {

    static final String TYPE = "PaymentSucceeded";
    static final String CONSUMER = "booking-service.payment-succeeded";

    /** booking-service's copy of payment-service's payload: only what it needs. */
    public record PaymentSucceededPayload(Long paymentId, Long bookingId, BigDecimal amount) {
    }

    private final EnvelopeReader reader;
    private final Inbox inbox;
    private final BookingTransitions transitions;

    public PaymentSucceededListener(EnvelopeReader reader, Inbox inbox, BookingTransitions transitions) {
        this.reader = reader;
        this.inbox = inbox;
        this.transitions = transitions;
    }

    @KafkaListener(topics = "${ticketflow.kafka.topics.payment-succeeded}", groupId = "booking-service")
    @Transactional
    public void onPaymentSucceeded(ConsumerRecord<String, String> record) {
        EventEnvelope<PaymentSucceededPayload> message = reader.read(record.value(), TYPE,
                PaymentSucceededPayload.class);
        if (message.payload().bookingId() == null) {
            throw new InvalidMessageException("bookingId is required");
        }
        if (!inbox.firstDelivery(CONSUMER, message.eventId())) {
            return;
        }
        transitions.confirmPaid(message.payload().bookingId());
    }
}
