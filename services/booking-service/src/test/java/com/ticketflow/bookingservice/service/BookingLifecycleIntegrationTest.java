package com.ticketflow.bookingservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.ticketflow.bookingservice.client.CustomerClient;
import com.ticketflow.bookingservice.client.EventClient;
import com.ticketflow.bookingservice.client.dto.CustomerResponse;
import com.ticketflow.bookingservice.client.dto.EventResponse;
import com.ticketflow.bookingservice.dto.BookingRequest;
import com.ticketflow.bookingservice.dto.BookingResponse;
import com.ticketflow.bookingservice.entity.Booking;
import com.ticketflow.bookingservice.entity.BookingStatus;
import com.ticketflow.bookingservice.entity.CancellationReason;
import com.ticketflow.bookingservice.exception.InvalidBookingStateException;
import com.ticketflow.bookingservice.exception.NotEnoughSeatsException;
import com.ticketflow.bookingservice.exception.RemoteConflictException;
import com.ticketflow.bookingservice.messaging.PaymentSucceededListener;
import com.ticketflow.bookingservice.repository.BookingRepository;
import com.ticketflow.messaging.kafka.InvalidMessageException;
import com.ticketflow.messaging.outbox.OutboxEvent;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Real transactions and database (H2): each state change and its outbox
 * message are written together; payment, cancellation and expiry flows.
 * Remote services are mocked; nothing is sent to Kafka (relay off in tests).
 */
@SpringBootTest
class BookingLifecycleIntegrationTest {

    private static final long CUSTOMER_ID = 7L;
    private static final long EVENT_ID = 42L;

    @MockitoBean
    EventClient eventClient;
    @MockitoBean
    CustomerClient customerClient;

    @Autowired
    BookingService service;
    @Autowired
    BookingRepository repository;
    @Autowired
    BookingExpiryJob expiryJob;
    @Autowired
    PaymentSucceededListener paymentListener;
    @Autowired
    EntityManager entityManager;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    JsonMapper jsonMapper;

    @BeforeEach
    void setUp() {
        tx.executeWithoutResult(s -> {
            entityManager.createQuery("delete from OutboxEvent").executeUpdate();
            entityManager.createQuery("delete from ProcessedMessage").executeUpdate();
            entityManager.createQuery("delete from Booking").executeUpdate();
        });
        when(customerClient.getCustomer(CUSTOMER_ID)).thenReturn(new CustomerResponse(CUSTOMER_ID));
        when(eventClient.getEvent(EVENT_ID)).thenReturn(new EventResponse(EVENT_ID, "PUBLISHED", 100,
                new BigDecimal("150.00")));
        when(eventClient.reserveSeats(eq(EVENT_ID), any())).thenReturn(new EventResponse(EVENT_ID, "PUBLISHED", 97,
                new BigDecimal("150.00")));
    }

    private List<OutboxEvent> outbox() {
        return entityManager.createQuery("select o from OutboxEvent o order by o.id", OutboxEvent.class)
                .getResultList();
    }

    private JsonNode payload(OutboxEvent row) {
        return jsonMapper.readTree(row.getPayload()).get("payload");
    }

    private static String paymentSucceeded(String messageId, long bookingId) {
        return """
                {"eventId":"%s","type":"PaymentSucceeded","version":1,"occurredAt":"2026-11-20T20:00:00Z",
                 "payload":{"paymentId":3,"bookingId":%d,"amount":450.00}}
                """.formatted(messageId, bookingId);
    }

    private void deliver(String json) {
        paymentListener.onPaymentSucceeded(new ConsumerRecord<>("ticketflow.payment.succeeded", 0, 0, "k", json));
    }

    @Test
    void createdBookingWaitsForPaymentAndBookingCreatedIsInTheOutbox() {
        BookingResponse created = service.create(new BookingRequest(CUSTOMER_ID, EVENT_ID, 3));

        assertThat(created.status()).isEqualTo(BookingStatus.PENDING_PAYMENT);
        assertThat(created.expiresAt()).isAfter(Instant.now().plusSeconds(800));
        List<OutboxEvent> outbox = outbox();
        assertThat(outbox).singleElement().satisfies(row -> {
            assertThat(row.getType()).isEqualTo("BookingCreated");
            assertThat(row.getTopic()).isEqualTo("ticketflow.booking.created");
            assertThat(row.getMessageKey()).isEqualTo(String.valueOf(created.id()));
            assertThat(row.getPublishedAt()).isNull();
        });
        JsonNode payload = payload(outbox.get(0));
        assertThat(payload.get("bookingId").asLong()).isEqualTo(created.id());
        assertThat(payload.get("totalPrice").decimalValue()).isEqualByComparingTo("450.00");
        assertThat(payload.get("expiresAt").asString()).isNotBlank();
    }

    @Test
    void refusedReservationLeavesACancelledBookingAndBookingCancelledForTheRelease() {
        when(eventClient.reserveSeats(eq(EVENT_ID), any())).thenThrow(new RemoteConflictException("event-service"));

        assertThatThrownBy(() -> service.create(new BookingRequest(CUSTOMER_ID, EVENT_ID, 3)))
                .isInstanceOf(NotEnoughSeatsException.class);

        Booking booking = repository.findAll().getFirst();
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(booking.getCancellationReason()).isEqualTo(CancellationReason.RESERVATION_REFUSED);
        assertThat(outbox()).singleElement().satisfies(row -> {
            assertThat(row.getType()).isEqualTo("BookingCancelled");
            assertThat(payload(row).get("previousStatus").asString()).isEqualTo("RESERVING");
        });
    }

    @Test
    void paymentConfirmsTheBookingOnceEvenIfDeliveredTwice() {
        Long id = service.create(new BookingRequest(CUSTOMER_ID, EVENT_ID, 3)).id();
        String message = paymentSucceeded("6f1d2c3b-0000-4000-8000-00000000a001", id);

        deliver(message);
        deliver(message);

        assertThat(service.get(id).status()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(service.get(id).expiresAt()).isNull();
        assertThat(outbox()).extracting(OutboxEvent::getType).containsExactly("BookingCreated", "BookingConfirmed");
    }

    @Test
    void paymentForAnUnknownBookingFailsSoItIsRetriedThenDeadLettered() {
        assertThatThrownBy(() -> deliver(paymentSucceeded("6f1d2c3b-0000-4000-8000-00000000a002", 999_999)))
                .hasMessageContaining("999999");
        assertThatThrownBy(() -> deliver("{not json")).isInstanceOf(InvalidMessageException.class);
    }

    @Test
    void customerCanCancelAPendingOrConfirmedBookingOnce() {
        Long id = service.create(new BookingRequest(CUSTOMER_ID, EVENT_ID, 3)).id();
        deliver(paymentSucceeded("6f1d2c3b-0000-4000-8000-00000000a003", id));

        BookingResponse cancelled = service.cancel(id);

        assertThat(cancelled.status()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(cancelled.cancellationReason()).isEqualTo(CancellationReason.CUSTOMER);
        OutboxEvent last = outbox().getLast();
        assertThat(last.getType()).isEqualTo("BookingCancelled");
        assertThat(payload(last).get("reason").asString()).isEqualTo("CUSTOMER");
        assertThat(payload(last).get("previousStatus").asString()).isEqualTo("CONFIRMED");
        assertThatThrownBy(() -> service.cancel(id)).isInstanceOf(InvalidBookingStateException.class);
    }

    @Test
    void paymentArrivingAfterExpiryDoesNotConfirm() {
        Long id = service.create(new BookingRequest(CUSTOMER_ID, EVENT_ID, 3)).id();
        expire(id);
        expiryJob.run();

        deliver(paymentSucceeded("6f1d2c3b-0000-4000-8000-00000000a004", id));

        assertThat(service.get(id).status()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(service.get(id).cancellationReason()).isEqualTo(CancellationReason.PAYMENT_TIMEOUT);
        assertThat(outbox()).extracting(OutboxEvent::getType).containsExactly("BookingCreated", "BookingCancelled");
    }

    @Test
    void expiryJobCancelsUnpaidAndStuckBookingsButNotPaidOnes() {
        Long unpaid = service.create(new BookingRequest(CUSTOMER_ID, EVENT_ID, 1)).id();
        Long paid = service.create(new BookingRequest(CUSTOMER_ID, EVENT_ID, 1)).id();
        Long fresh = service.create(new BookingRequest(CUSTOMER_ID, EVENT_ID, 1)).id();
        // Deadline just passed: still in the grace period (a payment may be in flight).
        Long justLate = service.create(new BookingRequest(CUSTOMER_ID, EVENT_ID, 1)).id();
        setDeadline(justLate, Instant.now().minusSeconds(30));
        deliver(paymentSucceeded("6f1d2c3b-0000-4000-8000-00000000a005", paid));
        expire(unpaid);
        Long stuck = tx.execute(s -> {
            Booking booking = new Booking(CUSTOMER_ID, EVENT_ID, 2, BigDecimal.TEN);
            // createdAt is not updatable: set it before the INSERT.
            ReflectionTestUtils.setField(booking, "createdAt", Instant.now().minusSeconds(3600));
            return repository.save(booking).getId();
        });

        expiryJob.run();

        assertThat(service.get(unpaid).cancellationReason()).isEqualTo(CancellationReason.PAYMENT_TIMEOUT);
        assertThat(service.get(stuck).cancellationReason()).isEqualTo(CancellationReason.RESERVATION_FAILED);
        assertThat(service.get(paid).status()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(service.get(fresh).status()).isEqualTo(BookingStatus.PENDING_PAYMENT);
        assertThat(service.get(justLate).status()).isEqualTo(BookingStatus.PENDING_PAYMENT);
    }

    /** Deadline passed more than the grace period ago (2m by default). */
    private void expire(Long id) {
        setDeadline(id, Instant.now().minusSeconds(181));
    }

    private void setDeadline(Long id, Instant expiresAt) {
        tx.executeWithoutResult(s -> ReflectionTestUtils.setField(repository.findById(id).orElseThrow(),
                "expiresAt", expiresAt));
    }
}
