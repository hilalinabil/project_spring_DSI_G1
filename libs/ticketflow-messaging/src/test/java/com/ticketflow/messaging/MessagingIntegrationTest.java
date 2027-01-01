package com.ticketflow.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ticketflow.messaging.inbox.Inbox;
import com.ticketflow.messaging.kafka.EnvelopeReader;
import com.ticketflow.messaging.kafka.InvalidMessageException;
import com.ticketflow.messaging.outbox.OutboxEvent;
import com.ticketflow.messaging.outbox.OutboxRelay;
import com.ticketflow.messaging.outbox.OutboxWriter;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
class MessagingIntegrationTest {

    private static final String TOPIC = "ticketflow.test.happened";

    record TestPayload(Long id, BigDecimal amount) {
    }

    @MockitoBean
    KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    OutboxWriter writer;
    @Autowired
    OutboxRelay relay;
    @Autowired
    Inbox inbox;
    @Autowired
    EnvelopeReader reader;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    EntityManager entityManager;

    @BeforeEach
    void clean() {
        tx.executeWithoutResult(s -> {
            entityManager.createQuery("delete from OutboxEvent").executeUpdate();
            entityManager.createQuery("delete from ProcessedMessage").executeUpdate();
        });
        reset(kafkaTemplate);
    }

    private static CompletableFuture<SendResult<String, String>> acked() {
        return CompletableFuture.completedFuture(new SendResult<>(new ProducerRecord<>(TOPIC, "k", "v"),
                new RecordMetadata(new TopicPartition(TOPIC, 0), 0, 0, 0, 1, 1)));
    }

    private List<OutboxEvent> rows() {
        return entityManager.createQuery("select o from OutboxEvent o order by o.id", OutboxEvent.class)
                .getResultList();
    }

    @Test
    void appendRequiresTheCallersTransaction() {
        assertThatThrownBy(() -> writer.append(TOPIC, 1, EventEnvelope.of("TestHappened", 1, "x")))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void rolledBackBusinessTransactionLeavesNoMessage() {
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            writer.append(TOPIC, 1, EventEnvelope.of("TestHappened", 1, "x"));
            throw new IllegalStateException("business failure");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(rows()).isEmpty();
    }

    @Test
    void relayPublishesInOrderKeyedAndMarksRowsPublished() {
        EventEnvelope<TestPayload> first = EventEnvelope.of("TestHappened", 1, new TestPayload(7L, new BigDecimal("1.50")));
        EventEnvelope<TestPayload> second = EventEnvelope.of("TestHappened", 1, new TestPayload(8L, BigDecimal.TEN));
        tx.executeWithoutResult(s -> {
            writer.append(TOPIC, 7L, first);
            writer.append(TOPIC, 8L, second);
        });
        when(kafkaTemplate.send(eq(TOPIC), anyString(), anyString())).thenReturn(acked());

        assertThat(relay.relay()).isEqualTo(2);

        var order = org.mockito.Mockito.inOrder(kafkaTemplate);
        order.verify(kafkaTemplate).send(eq(TOPIC), eq("7"), org.mockito.ArgumentMatchers.contains(first.eventId().toString()));
        order.verify(kafkaTemplate).send(eq(TOPIC), eq("8"), org.mockito.ArgumentMatchers.contains(second.eventId().toString()));
        assertThat(rows()).allSatisfy(row -> assertThat(row.getPublishedAt()).isNotNull());
        assertThat(relay.pendingCount()).isZero();
        assertThat(relay.relay()).isZero();
    }

    @Test
    void failedSendKeepsTheRowStopsTheBatchAndIsRetriedNextRun() {
        tx.executeWithoutResult(s -> {
            writer.append(TOPIC, 1L, EventEnvelope.of("TestHappened", 1, "a"));
            writer.append(TOPIC, 2L, EventEnvelope.of("TestHappened", 1, "b"));
        });
        when(kafkaTemplate.send(eq(TOPIC), eq("1"), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new TimeoutException("broker down")))
                .thenReturn(acked());
        when(kafkaTemplate.send(eq(TOPIC), eq("2"), anyString())).thenReturn(acked());

        assertThat(relay.relay()).isZero();
        verify(kafkaTemplate, never()).send(eq(TOPIC), eq("2"), anyString());
        assertThat(rows().get(0).getAttempts()).isEqualTo(1);
        assertThat(rows().get(0).getLastError()).contains("broker down");
        assertThat(relay.pendingCount()).isEqualTo(2);

        assertThat(relay.relay()).isEqualTo(2);
        assertThat(relay.pendingCount()).isZero();
        assertThat(rows().get(0).getLastError()).isNull();
    }

    @Test
    void inboxReportsDuplicatesPerConsumer() {
        UUID messageId = UUID.randomUUID();
        Boolean first = tx.execute(s -> inbox.firstDelivery("consumer-a", messageId));
        Boolean again = tx.execute(s -> inbox.firstDelivery("consumer-a", messageId));
        Boolean otherConsumer = tx.execute(s -> inbox.firstDelivery("consumer-b", messageId));

        assertThat(first).isTrue();
        assertThat(again).isFalse();
        assertThat(otherConsumer).isTrue();
    }

    @Test
    void inboxMarkIsRolledBackWithTheBusinessChange() {
        UUID messageId = UUID.randomUUID();
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            inbox.firstDelivery("consumer-a", messageId);
            throw new IllegalStateException("handler failed");
        })).isInstanceOf(IllegalStateException.class);

        Boolean retried = tx.execute(s -> inbox.firstDelivery("consumer-a", messageId));
        assertThat(retried).isTrue();
    }

    @Test
    void readerParsesTheEnvelopeAndIgnoresUnknownProperties() {
        String json = """
                {"eventId":"6f1d2c3b-0000-4000-8000-000000000001","type":"TestHappened","version":1,
                 "occurredAt":"2026-11-20T20:00:00.123Z","payload":{"id":7,"amount":1.50,"newField":true},
                 "addedLater":"x"}
                """;

        EventEnvelope<TestPayload> envelope = reader.read(json, "TestHappened", TestPayload.class);

        assertThat(envelope.eventId()).isEqualTo(UUID.fromString("6f1d2c3b-0000-4000-8000-000000000001"));
        assertThat(envelope.payload().id()).isEqualTo(7L);
        assertThat(envelope.payload().amount()).isEqualByComparingTo("1.50");
    }

    @Test
    void readerRejectsUnreadableIncompleteOrUnexpectedMessages() {
        assertThatThrownBy(() -> reader.read("{not json", "TestHappened", TestPayload.class))
                .isInstanceOf(InvalidMessageException.class).hasMessageContaining("unreadable");
        assertThatThrownBy(() -> reader.read("{\"type\":\"TestHappened\",\"version\":1,\"payload\":{}}", "TestHappened",
                TestPayload.class)).isInstanceOf(InvalidMessageException.class).hasMessageContaining("eventId");
        assertThatThrownBy(() -> reader.read("""
                {"eventId":"6f1d2c3b-0000-4000-8000-000000000001","type":"Other","version":1,"payload":{"id":1}}
                """, "TestHappened", TestPayload.class))
                .isInstanceOf(InvalidMessageException.class).hasMessageContaining("unexpected type");
        assertThatThrownBy(() -> reader.read(null, "TestHappened", TestPayload.class))
                .isInstanceOf(InvalidMessageException.class);
    }
}
