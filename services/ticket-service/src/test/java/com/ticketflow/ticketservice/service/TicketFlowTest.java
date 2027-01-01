package com.ticketflow.ticketservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.ticketservice.dto.TicketResponse;
import com.ticketflow.ticketservice.entity.TicketStatus;
import com.ticketflow.ticketservice.messaging.BookingListeners;
import com.ticketflow.ticketservice.repository.TicketRepository;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
class TicketFlowTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    BookingListeners listeners;
    @Autowired
    TicketService service;
    @Autowired
    TicketRepository repository;

    @BeforeEach
    void clean() {
        repository.deleteAll();
    }

    private void confirmed(long bookingId, int quantity) {
        listeners.onBookingConfirmed(new ConsumerRecord<>("t", 0, 0, "k", """
                {"eventId":"%s","type":"BookingConfirmed","version":1,"occurredAt":"2026-11-20T20:00:00Z",
                 "payload":{"bookingId":%d,"eventId":4,"customerId":1,"quantity":%d,"totalPrice":300.00}}
                """.formatted(UUID.randomUUID(), bookingId, quantity)));
    }

    private void cancelled(long bookingId) {
        listeners.onBookingCancelled(new ConsumerRecord<>("t", 0, 0, "k", """
                {"eventId":"%s","type":"BookingCancelled","version":1,"occurredAt":"2026-11-20T20:00:00Z",
                 "payload":{"bookingId":%d,"eventId":4,"customerId":1,"quantity":2,"totalPrice":300.00,
                            "reason":"CUSTOMER","previousStatus":"CONFIRMED"}}
                """.formatted(UUID.randomUUID(), bookingId)));
    }

    private static MockHttpServletRequestBuilder asCustomer1(MockHttpServletRequestBuilder request) {
        return request.header("X-User-Id", "alice-sub").header("X-Customer-Id", "1").header("X-User-Roles", "CUSTOMER");
    }

    private static MockHttpServletRequestBuilder asStaff(MockHttpServletRequestBuilder request) {
        return request.header("X-User-Id", "staff-sub").header("X-User-Roles", "STAFF");
    }

    @Test
    void customersSeeOnlyTheirTicketsAndCannotCheckIn() throws Exception {
        confirmed(24, 1);
        String code = service.byBooking(24L).getFirst().code();

        mockMvc.perform(asCustomer1(get("/api/tickets/{code}", code))).andExpect(status().isOk());
        mockMvc.perform(get("/api/tickets/{code}", code).header("X-User-Id", "bob").header("X-Customer-Id", "2")
                .header("X-User-Roles", "CUSTOMER")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/tickets").param("bookingId", "24").header("X-User-Id", "bob")
                .header("X-Customer-Id", "2").header("X-User-Roles", "CUSTOMER")).andExpect(status().isForbidden());
        mockMvc.perform(asCustomer1(post("/api/tickets/{code}/check-in", code))).andExpect(status().isForbidden());
        mockMvc.perform(asCustomer1(get("/api/tickets"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void confirmedBookingGetsOneUniqueTicketPerSeatOnce() throws Exception {
        confirmed(20, 3);
        confirmed(20, 3); // redelivered

        List<TicketResponse> tickets = service.byBooking(20L);
        assertThat(tickets).hasSize(3).extracting(TicketResponse::seatIndex).containsExactly(1, 2, 3);
        assertThat(tickets).extracting(TicketResponse::code).doesNotHaveDuplicates()
                .allMatch(code -> code.matches("[2-9A-HJ-NP-Z]{12}"));
        mockMvc.perform(asCustomer1(get("/api/tickets")).param("bookingId", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].status").value("VALID"));
    }

    @Test
    void ticketGetsInOnce() throws Exception {
        confirmed(21, 1);
        String code = service.byBooking(21L).getFirst().code();

        mockMvc.perform(asStaff(post("/api/tickets/{code}/check-in", code.toLowerCase())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("USED"));
        mockMvc.perform(asStaff(post("/api/tickets/{code}/check-in", code)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("ticket " + code + " is USED: already checked in"));
        mockMvc.perform(asStaff(get("/api/tickets/ZZZZZZZZZZZZ"))).andExpect(status().isNotFound());
        mockMvc.perform(asStaff(get("/api/tickets/bad"))).andExpect(status().isBadRequest());
    }

    @Test
    void cancelledBookingVoidsItsTicketsWhichCannotBeUsed() throws Exception {
        confirmed(22, 2);
        cancelled(22);

        assertThat(service.byBooking(22L)).extracting(TicketResponse::status).containsOnly(TicketStatus.VOID);
        String code = service.byBooking(22L).getFirst().code();
        mockMvc.perform(asStaff(post("/api/tickets/{code}/check-in", code))).andExpect(status().isConflict());
    }

    @Test
    void cancellationOvertakingTheConfirmationMeansNoTicket() {
        cancelled(23);
        confirmed(23, 2); // late

        assertThat(service.byBooking(23L)).isEmpty();
    }
}
