package com.ticketflow.notificationservice.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.notificationservice.entity.Notification;
import com.ticketflow.notificationservice.entity.NotificationType;
import com.ticketflow.notificationservice.repository.NotificationRepository;
import java.time.Duration;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Real listener containers against an embedded KRaft broker: every topic, a
 * duplicate delivery (durable inbox), a poison message (dead-letter topic), and
 * a cancellation during creation (nobody notified).
 */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=true")
@AutoConfigureMockMvc
@EmbeddedKafka(partitions = 1, topics = {"ticketflow.booking.created", "ticketflow.booking.created.dlt",
        "ticketflow.booking.confirmed", "ticketflow.booking.cancelled", "ticketflow.payment.failed",
        "ticketflow.payment.refunded"}, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class NotificationListenersTest {

    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    NotificationRepository repository;
    @Autowired
    EmbeddedKafkaBroker broker;
    @Autowired
    MockMvc mockMvc;

    private static String message(String id, String type, String payload) {
        return """
                {"eventId":"6f1d2c3b-0000-4000-8000-%012d","type":"%s","version":1,
                 "occurredAt":"2026-11-20T20:00:00Z","payload":%s,"addedLater":"ignored"}
                """.formatted(Long.parseLong(id), type, payload);
    }

    @Test
    void everyTopicNotifiesOnceAndPoisonGoesToTheDeadLetterTopic() throws Exception {
        String created = message("1", "BookingCreated", """
                {"bookingId":7,"eventId":4,"customerId":1,"quantity":2,"totalPrice":200.00,
                 "expiresAt":"2026-11-20T20:15:00Z"}""");
        kafkaTemplate.send("ticketflow.booking.created", "7", created).get();
        kafkaTemplate.send("ticketflow.booking.created", "7", created).get();   // redelivered
        kafkaTemplate.send("ticketflow.booking.created", "8", "{not json").get();
        kafkaTemplate.send("ticketflow.payment.failed", "7", message("2", "PaymentFailed", """
                {"paymentId":3,"bookingId":7,"customerId":1,"amount":200.00,"reason":"insufficient funds",
                 "failedAttempts":1}""")).get();
        kafkaTemplate.send("ticketflow.booking.confirmed", "7", message("3", "BookingConfirmed", """
                {"bookingId":7,"eventId":4,"customerId":1,"quantity":2,"totalPrice":200.00}""")).get();
        kafkaTemplate.send("ticketflow.booking.cancelled", "7", message("4", "BookingCancelled", """
                {"bookingId":7,"eventId":4,"customerId":1,"quantity":2,"totalPrice":200.00,
                 "reason":"CUSTOMER","previousStatus":"CONFIRMED"}""")).get();
        kafkaTemplate.send("ticketflow.payment.refunded", "7", message("5", "PaymentRefunded", """
                {"paymentId":3,"bookingId":7,"customerId":1,"amount":200.00}""")).get();
        kafkaTemplate.send("ticketflow.booking.cancelled", "9", message("6", "BookingCancelled", """
                {"bookingId":9,"eventId":4,"customerId":1,"quantity":1,"totalPrice":100.00,
                 "reason":"RESERVATION_REFUSED","previousStatus":"RESERVING"}""")).get();

        await(() -> repository.count() >= 5);
        Thread.sleep(1000); // a duplicate or the skipped cancellation would show up by now

        assertThat(repository.findAll()).extracting(Notification::getType).containsExactlyInAnyOrder(
                NotificationType.BOOKING_CREATED, NotificationType.PAYMENT_FAILED,
                NotificationType.BOOKING_CONFIRMED, NotificationType.BOOKING_CANCELLED,
                NotificationType.PAYMENT_REFUNDED);
        assertThat(repository.findAll()).filteredOn(n -> n.getType() == NotificationType.BOOKING_CANCELLED)
                .singleElement().extracting(Notification::getMessage)
                .isEqualTo("Booking #7 cancelled at your request. 200.00 will be refunded.");
        assertThat(repository.findAll()).allSatisfy(n -> assertThat(n.getBookingId()).isEqualTo(7L));

        mockMvc.perform(get("/api/notifications").header("X-User-Id", "alice-sub").header("X-Customer-Id", "1")
                        .header("X-User-Roles", "CUSTOMER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(5));
        mockMvc.perform(get("/api/notifications").param("customerId", "1").header("X-User-Id", "bob")
                .header("X-Customer-Id", "2").header("X-User-Roles", "CUSTOMER")).andExpect(status().isForbidden());

        Map<String, Object> props = KafkaTestUtils.consumerProps(broker, "dlt-reader", true);
        try (Consumer<String, String> consumer = new DefaultKafkaConsumerFactory<>(props,
                new StringDeserializer(), new StringDeserializer()).createConsumer()) {
            broker.consumeFromAnEmbeddedTopic(consumer, "ticketflow.booking.created.dlt");
            ConsumerRecord<String, String> dead = KafkaTestUtils.getSingleRecord(consumer,
                    "ticketflow.booking.created.dlt", Duration.ofSeconds(20));
            assertThat(dead.value()).isEqualTo("{not json");
            assertThat(dead.key()).isEqualTo("8");
        }
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("condition not met within 30 s");
            }
            Thread.sleep(100);
        }
    }
}
