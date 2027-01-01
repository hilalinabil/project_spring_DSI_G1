package com.ticketflow.eventservice.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketflow.eventservice.dto.EventRequest;
import com.ticketflow.eventservice.entity.SeatReservation;
import com.ticketflow.eventservice.repository.EventRepository;
import com.ticketflow.eventservice.repository.SeatReservationRepository;
import com.ticketflow.eventservice.service.EventService;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;

/**
 * Real listener against an embedded broker: a BookingCancelled gives the seats
 * back exactly once (even if delivered twice); a poison message goes to the
 * dead-letter topic and does not block the partition.
 */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=true")
@EmbeddedKafka(partitions = 1, topics = {"ticketflow.booking.cancelled", "ticketflow.booking.cancelled.dlt"},
        bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class BookingCancelledListenerTest {

    private static final String TOPIC = "ticketflow.booking.cancelled";

    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    EventService eventService;
    @Autowired
    EventRepository events;
    @Autowired
    SeatReservationRepository reservations;
    @Autowired
    EmbeddedKafkaBroker broker;

    private static String cancelled(String messageId, long bookingId, long eventId) {
        return """
                {"eventId":"%s","type":"BookingCancelled","version":1,"occurredAt":"2026-11-20T20:00:00Z",
                 "payload":{"bookingId":%d,"eventId":%d,"customerId":1,"quantity":3,"reason":"CUSTOMER"}}
                """.formatted(messageId, bookingId, eventId);
    }

    @Test
    void cancelledBookingGetsItsSeatsBackOnceAndPoisonGoesToTheDeadLetterTopic() throws Exception {
        Long eventId = eventService.create(new EventRequest("Concert", "desc", "Arena", "Rabat",
                LocalDateTime.now().plusDays(10), new BigDecimal("100.00"), 10)).id();
        eventService.publish(eventId);
        eventService.reserveSeats(eventId, 900L, 3);
        assertThat(events.findById(eventId).orElseThrow().getAvailableSeats()).isEqualTo(7);

        String message = cancelled("6f1d2c3b-0000-4000-8000-00000000c001", 900, eventId);
        kafkaTemplate.send(TOPIC, "900", "{not json").get();
        kafkaTemplate.send(TOPIC, "900", message).get();
        kafkaTemplate.send(TOPIC, "900", message).get();   // redelivered

        await(() -> reservations.findById(900L).map(r -> !r.isReserved()).orElse(false));
        Thread.sleep(500); // let the duplicate be processed too
        assertThat(events.findById(eventId).orElseThrow().getAvailableSeats()).isEqualTo(10);
        assertThat(reservations.findById(900L).orElseThrow().getStatus()).isEqualTo(SeatReservation.Status.RELEASED);

        Map<String, Object> props = KafkaTestUtils.consumerProps(broker, "dlt-reader", true);
        try (Consumer<String, String> consumer = new DefaultKafkaConsumerFactory<>(props,
                new StringDeserializer(), new StringDeserializer()).createConsumer()) {
            broker.consumeFromAnEmbeddedTopic(consumer, TOPIC + ".dlt");
            ConsumerRecord<String, String> dead = KafkaTestUtils.getSingleRecord(consumer, TOPIC + ".dlt",
                    Duration.ofSeconds(20));
            assertThat(dead.value()).isEqualTo("{not json");
            assertThat(dead.headers().lastHeader("kafka_dlt-exception-message")).isNotNull();
        }
    }

    @Test
    void cancellationBeforeTheReservationBlocksTheLateReservation() throws Exception {
        Long eventId = eventService.create(new EventRequest("Play", "desc", "Theatre", "Fes",
                LocalDateTime.now().plusDays(10), new BigDecimal("50.00"), 5)).id();
        eventService.publish(eventId);

        kafkaTemplate.send(TOPIC, "901", cancelled("6f1d2c3b-0000-4000-8000-00000000c002", 901, eventId)).get();
        await(() -> reservations.findById(901L).isPresent());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> eventService.reserveSeats(eventId, 901L, 2))
                .hasMessageContaining("was cancelled");
        assertThat(events.findById(eventId).orElseThrow().getAvailableSeats()).isEqualTo(5);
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
