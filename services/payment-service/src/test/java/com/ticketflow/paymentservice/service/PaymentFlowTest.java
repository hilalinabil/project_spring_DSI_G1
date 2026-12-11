package com.ticketflow.paymentservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.messaging.outbox.OutboxEvent;
import com.ticketflow.paymentservice.entity.PaymentStatus;
import com.ticketflow.paymentservice.messaging.BookingListeners;
import com.ticketflow.paymentservice.repository.PaymentRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
class PaymentFlowTest {

    private static final String GOOD_CARD = "4242 4242 4242 4242";
    private static final String DECLINED_CARD = "4000 0000 0000 0002";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    BookingListeners listeners;
    @Autowired
    PaymentRepository repository;
    @Autowired
    EntityManager entityManager;
    @Autowired
    TransactionTemplate tx;

    @BeforeEach
    void clean() {
        tx.executeWithoutResult(s -> {
            entityManager.createQuery("delete from OutboxEvent").executeUpdate();
            entityManager.createQuery("delete from Payment").executeUpdate();
        });
    }

    private void bookingCreated(long bookingId) {
        listeners.onBookingCreated(record("""
                {"eventId":"%s","type":"BookingCreated","version":1,"occurredAt":"2026-11-20T20:00:00Z",
                 "payload":{"bookingId":%d,"eventId":4,"customerId":1,"quantity":3,"totalPrice":450.00,
                            "expiresAt":"2030-01-01T00:00:00Z"}}
                """.formatted(UUID.randomUUID(), bookingId)));
    }

    private void bookingCreatedWithDeadline(long bookingId, Instant expiresAt) {
        listeners.onBookingCreated(record("""
                {"eventId":"%s","type":"BookingCreated","version":1,"occurredAt":"2026-11-20T20:00:00Z",
                 "payload":{"bookingId":%d,"eventId":4,"customerId":1,"quantity":3,"totalPrice":450.00,
                            "expiresAt":"%s"}}
                """.formatted(UUID.randomUUID(), bookingId, expiresAt)));
    }

    @Test
    void noPaymentAfterTheBookingsDeadline() throws Exception {
        bookingCreatedWithDeadline(18, Instant.now().minusSeconds(5));

        pay(18, "4242424242424242")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("the payment window of booking 18 has closed: the booking is being cancelled"));
        org.assertj.core.api.Assertions.assertThat(outboxTypes()).doesNotContain("PaymentSucceeded");
    }

    private void bookingCancelled(long bookingId) {
        listeners.onBookingCancelled(record("""
                {"eventId":"%s","type":"BookingCancelled","version":1,"occurredAt":"2026-11-20T20:00:00Z",
                 "payload":{"bookingId":%d,"eventId":4,"customerId":1,"quantity":3,"totalPrice":450.00,
                            "reason":"CUSTOMER","previousStatus":"PENDING_PAYMENT"}}
                """.formatted(UUID.randomUUID(), bookingId)));
    }

    private static ConsumerRecord<String, String> record(String json) {
        return new ConsumerRecord<>("topic", 0, 0, "k", json);
    }

    private ResultActions pay(long bookingId, String card) throws Exception {
        return mockMvc.perform(asCustomer1(post("/api/payments/bookings/{id}/pay", bookingId))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"cardHolder":"A Customer","cardNumber":"%s","expiry":"12/39","cvc":"123"}
                        """.formatted(card)));
    }

    /** Customer 1 owns every booking of these tests (headers as forwarded by the gateway). */
    private static MockHttpServletRequestBuilder asCustomer1(MockHttpServletRequestBuilder request) {
        return request.header("X-User-Id", "alice-sub").header("X-Customer-Id", "1").header("X-User-Roles", "CUSTOMER");
    }

    @Test
    void onlyTheOwnerOrAnAdminSeesAndPaysAPayment() throws Exception {
        bookingCreated(17);

        mockMvc.perform(get("/api/payments/bookings/17")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/payments/bookings/17").header("X-User-Id", "bob").header("X-Customer-Id", "2")
                .header("X-User-Roles", "CUSTOMER")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/payments/bookings/17/pay").header("X-User-Id", "bob").header("X-Customer-Id", "2")
                        .header("X-User-Roles", "CUSTOMER").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardHolder\":\"B\",\"cardNumber\":\"4242424242424242\",\"expiry\":\"12/39\",\"cvc\":\"123\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/payments/bookings/17").header("X-User-Id", "admin").header("X-User-Roles", "ADMIN"))
                .andExpect(status().isOk());
        mockMvc.perform(asCustomer1(get("/api/payments"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    private List<String> outboxTypes() {
        return entityManager.createQuery("select o from OutboxEvent o order by o.id", OutboxEvent.class)
                .getResultList().stream().map(OutboxEvent::getType).toList();
    }

    @Test
    void bookingCreatedOpensAPendingPaymentForTheBookingsAmountOnce() throws Exception {
        bookingCreated(10);
        bookingCreated(10); // redelivered

        assertThat(repository.count()).isEqualTo(1);
        mockMvc.perform(asCustomer1(get("/api/payments/bookings/10")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.amount").value(450.00));
    }

    @Test
    void acceptedCardPaysAndPublishesPaymentSucceededWithoutStoringTheCard() throws Exception {
        bookingCreated(11);

        pay(11, GOOD_CARD).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.cardLast4").value("4242"))
                .andExpect(jsonPath("$.cardNumber").doesNotExist());

        assertThat(outboxTypes()).containsExactly("PaymentSucceeded");
        String json = entityManager.createQuery("select o.payload from OutboxEvent o", String.class).getSingleResult();
        assertThat(json).doesNotContain("4242 4242").doesNotContain("424242");
        pay(11, GOOD_CARD).andExpect(status().isConflict());
    }

    @Test
    void declinedCardIs402StaysPendingAndCanBeRetried() throws Exception {
        bookingCreated(12);

        pay(12, DECLINED_CARD).andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.message").value("payment of booking 12 declined: insufficient funds"));
        assertThat(repository.findByBookingId(12L).orElseThrow().getFailedAttempts()).isEqualTo(1);
        assertThat(repository.findByBookingId(12L).orElseThrow().getStatus()).isEqualTo(PaymentStatus.PENDING);

        pay(12, GOOD_CARD).andExpect(status().isOk());
        assertThat(outboxTypes()).containsExactly("PaymentFailed", "PaymentSucceeded");
    }

    @Test
    void invalidCardNumberIs400AndNothingIsRecorded() throws Exception {
        bookingCreated(13);

        pay(13, "4242 4242 4242 4241").andExpect(status().isBadRequest());
        mockMvc.perform(asCustomer1(post("/api/payments/bookings/13/pay")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"cardHolder\":\"A\",\"cardNumber\":\"4242424242424242\",\"expiry\":\"13/30\",\"cvc\":\"1\"}"))
                .andExpect(status().isBadRequest());

        assertThat(repository.findByBookingId(13L).orElseThrow().getFailedAttempts()).isZero();
        assertThat(outboxTypes()).isEmpty();
    }

    @Test
    void unknownBookingIs404() throws Exception {
        pay(999, GOOD_CARD).andExpect(status().isNotFound());
    }

    @Test
    void cancellationOfAPaidBookingRefundsIt() throws Exception {
        bookingCreated(14);
        pay(14, GOOD_CARD).andExpect(status().isOk());

        bookingCancelled(14);
        bookingCancelled(14); // redelivered: refunded once

        assertThat(repository.findByBookingId(14L).orElseThrow().getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(outboxTypes()).containsExactly("PaymentSucceeded", "PaymentRefunded");
    }

    @Test
    void cancellationOfAnUnpaidBookingCancelsThePayment() throws Exception {
        bookingCreated(15);
        bookingCancelled(15);

        pay(15, GOOD_CARD).andExpect(status().isConflict());
        assertThat(outboxTypes()).isEmpty();
    }

    @Test
    void cancellationArrivingBeforeCreationBlocksThePayment() throws Exception {
        bookingCancelled(16);
        bookingCreated(16); // late: ignored

        assertThat(repository.findByBookingId(16L).orElseThrow().getStatus()).isEqualTo(PaymentStatus.CANCELLED);
        pay(16, GOOD_CARD).andExpect(status().isConflict());
    }
}
