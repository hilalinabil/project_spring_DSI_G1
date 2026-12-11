package com.ticketflow.messaging.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.Column;
import org.junit.jupiter.api.Test;

/**
 * Regression: without an explicit length, an @Lob String is 255 long and MySQL
 * creates a TINYTEXT column that rejects every real message ("Data too long for
 * column 'payload'"). The H2 tests cannot see it (CLOB there), so the mapping
 * itself is checked: above 65,535 bytes MySQL picks MEDIUMTEXT.
 */
class OutboxEventMappingTest {

    @Test
    void payloadColumnIsLargeEnoughForMysqlToUseMediumtext() throws NoSuchFieldException {
        Column column = OutboxEvent.class.getDeclaredField("payload").getAnnotation(Column.class);

        assertThat(column.length()).isGreaterThan(65_535);
    }
}
