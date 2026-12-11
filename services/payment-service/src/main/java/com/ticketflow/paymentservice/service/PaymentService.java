package com.ticketflow.paymentservice.service;

import com.ticketflow.messaging.outbox.OutboxWriter;
import com.ticketflow.paymentservice.dto.PageResponse;
import com.ticketflow.paymentservice.dto.PayRequest;
import com.ticketflow.paymentservice.dto.PaymentResponse;
import com.ticketflow.paymentservice.entity.Payment;
import com.ticketflow.paymentservice.entity.PaymentStatus;
import com.ticketflow.paymentservice.exception.InvalidCardException;
import com.ticketflow.paymentservice.exception.PaymentDeclinedException;
import com.ticketflow.paymentservice.exception.PaymentNotFoundException;
import com.ticketflow.paymentservice.messaging.PaymentEvents;
import com.ticketflow.paymentservice.messaging.PaymentTopics;
import com.ticketflow.paymentservice.repository.PaymentRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every change of a payment and its message (outbox) are committed together.
 * Both Kafka handlers are idempotent by themselves (one payment per booking,
 * status checks), so a redelivered message changes nothing.
 */
@Service
@Transactional
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository repository;
    private final CardSimulator bank;
    private final OutboxWriter outbox;
    private final PaymentTopics topics;

    public PaymentService(PaymentRepository repository, CardSimulator bank, OutboxWriter outbox, PaymentTopics topics) {
        this.repository = repository;
        this.bank = bank;
        this.outbox = outbox;
        this.topics = topics;
    }

    /** BookingCreated: a PENDING payment for the booking's amount (nothing if it already exists). */
    public void openForBooking(Long bookingId, Long customerId, BigDecimal amount, Instant expiresAt) {
        if (repository.existsByBookingId(bookingId)) {
            log.info("Payment of booking {} already exists: BookingCreated ignored", bookingId);
            return;
        }
        repository.save(new Payment(bookingId, customerId, amount, expiresAt));
        log.info("Payment opened for booking {}: {} due", bookingId, amount);
    }

    /**
     * BookingCancelled: PENDING -> CANCELLED, SUCCEEDED -> REFUNDED (+ PaymentRefunded).
     * Topics are not ordered with each other: the cancellation may arrive BEFORE
     * BookingCreated. Then a CANCELLED payment is stored right away, so the late
     * BookingCreated finds it and opens nothing (the customer can never pay for
     * a cancelled booking).
     */
    public void onBookingCancelled(Long bookingId, Long customerId, BigDecimal amount) {
        Optional<Payment> existing = repository.findByBookingId(bookingId);
        if (existing.isEmpty()) {
            Payment payment = new Payment(bookingId, customerId, amount, null);
            payment.onBookingCancelled();
            repository.save(payment);
            log.info("Booking {} cancelled before its payment was opened: stored as CANCELLED", bookingId);
            return;
        }
        Payment payment = existing.get();
        PaymentStatus before = payment.getStatus();
        PaymentStatus after = payment.onBookingCancelled();
        if (before == PaymentStatus.SUCCEEDED) {
            // Simulated refund: a real one would call the PSP here (idempotency key = payment id).
            outbox.append(topics.paymentRefunded(), bookingId, PaymentEvents.refunded(payment));
            log.info("Booking {} cancelled after payment: {} refunded", bookingId, payment.getAmount());
        } else if (before != after) {
            log.info("Booking {} cancelled: payment {} -> {}", bookingId, before, after);
        }
    }

    /**
     * Pays the booking's amount by card (simulated). Accepted: SUCCEEDED +
     * PaymentSucceeded. Declined: stays PENDING, PaymentFailed, then 402 (the
     * failure IS committed: noRollbackFor).
     */
    @Transactional(noRollbackFor = PaymentDeclinedException.class)
    public PaymentResponse pay(Long bookingId, PayRequest request) {
        String digits = CardSimulator.digits(request.cardNumber());
        if (!CardSimulator.luhnValid(digits)) {
            throw new InvalidCardException("cardNumber: invalid card number");
        }
        Payment payment = find(bookingId);
        payment.requireOpenAt(Instant.now());
        String last4 = digits.substring(digits.length() - 4);
        Optional<String> declined = bank.authorize(digits, request.expiry());
        if (declined.isPresent()) {
            payment.fail(last4, declined.get());
            repository.flush(); // the id and attempt count are in the message
            outbox.append(topics.paymentFailed(), bookingId, PaymentEvents.failed(payment));
            log.info("Payment of booking {} declined ({}), attempt {}", bookingId, declined.get(),
                    payment.getFailedAttempts());
            throw new PaymentDeclinedException(bookingId, declined.get());
        }
        payment.succeed(last4);
        outbox.append(topics.paymentSucceeded(), bookingId, PaymentEvents.succeeded(payment));
        log.info("Payment of booking {} succeeded: {}", bookingId, payment.getAmount());
        return PaymentResponse.from(payment);
    }

    @Transactional(readOnly = true)
    public PaymentResponse get(Long bookingId) {
        return PaymentResponse.from(find(bookingId));
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentResponse> listByCustomer(Long customerId, int page, int size) {
        return PageResponse.from(repository.findByCustomerId(customerId,
                PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"))).map(PaymentResponse::from));
    }

    private Payment find(Long bookingId) {
        return repository.findByBookingId(bookingId).orElseThrow(() -> new PaymentNotFoundException(bookingId));
    }
}
