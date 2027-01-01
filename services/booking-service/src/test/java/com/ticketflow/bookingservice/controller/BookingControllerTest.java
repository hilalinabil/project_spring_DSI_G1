package com.ticketflow.bookingservice.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.bookingservice.dto.BookingRequest;
import com.ticketflow.bookingservice.dto.BookingResponse;
import com.ticketflow.bookingservice.dto.PageResponse;
import com.ticketflow.bookingservice.entity.BookingStatus;
import com.ticketflow.bookingservice.exception.BookingNotFoundException;
import com.ticketflow.bookingservice.exception.CustomerNotFoundException;
import com.ticketflow.bookingservice.exception.EventNotBookableException;
import com.ticketflow.bookingservice.exception.NotEnoughSeatsException;
import com.ticketflow.bookingservice.exception.ServiceUnavailableException;
import com.ticketflow.bookingservice.service.BookingService;
import feign.Request;
import feign.RetryableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@WebMvcTest(BookingController.class)
class BookingControllerTest {

    @Autowired
    WebApplicationContext context;

    /** Every request as customer 7 (identity headers forwarded by the gateway), unless a test overrides them. */
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").header("X-User-Id", "alice-sub").header("X-Customer-Id", "7")
                        .header("X-User-Roles", "CUSTOMER"))
                .build();
    }

    @MockitoBean
    BookingService service;

    private static final String VALID_BODY = """
            {"customerId":7,"eventId":42,"quantity":3}
            """;

    private static BookingResponse response(Long id) {
        return new BookingResponse(id, 7L, 42L, 3, new BigDecimal("150.00"), new BigDecimal("450.00"),
                BookingStatus.PENDING_PAYMENT, null, Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-01T00:15:00Z"));
    }

    @Test
    void createReturns201WithLocation() throws Exception {
        when(service.create(any())).thenReturn(response(5L));

        mockMvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/bookings/5"))
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.totalPrice").value(450.00))
                .andExpect(jsonPath("$.status").value("PENDING_PAYMENT"));
    }

    @Test
    void createRejectsQuantityOutOfRange() throws Exception {
        for (String quantity : List.of("0", "11")) {
            mockMvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"customerId\":7,\"eventId\":42,\"quantity\":" + quantity + "}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("quantity")))
                    .andExpect(jsonPath("$.path").value("/api/bookings"))
                    .andExpect(jsonPath("$.timestamp").exists());
        }
        verifyNoInteractions(service);
    }

    @Test
    void createRejectsMissingFields() throws Exception {
        mockMvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void unknownCustomerIs404() throws Exception {
        when(service.create(any())).thenThrow(new CustomerNotFoundException(7L));

        mockMvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("customer not found: 7"));
    }

    @Test
    void businessConflictsAre409() throws Exception {
        when(service.create(any())).thenThrow(new EventNotBookableException(42L, "DRAFT"))
                .thenThrow(new NotEnoughSeatsException(42L, 3));

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("Conflict"));
        }
    }

    @Test
    void dependencyDownIs503WithoutStackTrace() throws Exception {
        when(service.create(any())).thenThrow(new ServiceUnavailableException("event-service",
                new RuntimeException("Connection refused")));

        mockMvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("event-service is unavailable, try again later"))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test
    void openCircuitEscapingTheServiceIs503() throws Exception {
        when(service.create(any())).thenThrow(
                CallNotPermittedException.createCallNotPermittedException(CircuitBreaker.ofDefaults("event-service")));

        mockMvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message")
                        .value("event-service is unavailable (circuit breaker open), try again later"));
    }

    @Test
    void connectionErrorEscapingTheServiceIs503() throws Exception {
        Request request = Request.create(Request.HttpMethod.GET, "http://event-service/internal/events/42",
                Map.of(), null, StandardCharsets.UTF_8, null);
        when(service.create(any())).thenThrow(new RetryableException(-1, "Connection refused",
                Request.HttpMethod.GET, (Long) null, request));

        mockMvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("a remote service is unavailable, try again later"));
    }

    @Test
    void getUnknownBookingIs404() throws Exception {
        when(service.get(99L)).thenThrow(new BookingNotFoundException(99L));

        mockMvc.perform(get("/api/bookings/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void listByCustomerIsPaginatedAndBounded() throws Exception {
        when(service.listByCustomer(7L, 0, 20))
                .thenReturn(new PageResponse<>(List.of(response(5L)), 0, 20, 1, 1));

        mockMvc.perform(get("/api/bookings").param("customerId", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(5))
                .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(get("/api/bookings").param("customerId", "7").param("size", "51"))
                .andExpect(status().isBadRequest());
        // A customer only lists their own bookings...
        mockMvc.perform(get("/api/bookings")).andExpect(status().isOk());
        mockMvc.perform(get("/api/bookings").param("customerId", "8")).andExpect(status().isForbidden());
        // ...an ADMIN must say whose.
        mockMvc.perform(get("/api/bookings").header("X-User-Roles", "ADMIN"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("customerId: is required"));
    }

    @Test
    void theCallerIsTheCustomerUnlessAnAdminBooksForSomeoneElse() throws Exception {
        when(service.create(any())).thenReturn(response(5L));
        String otherCustomer = "{\"customerId\":99,\"eventId\":42,\"quantity\":3}";

        mockMvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content(otherCustomer))
                .andExpect(status().isCreated());
        verify(service).create(new BookingRequest(7L, 42L, 3));

        mockMvc.perform(post("/api/bookings").header("X-User-Roles", "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON).content(otherCustomer))
                .andExpect(status().isCreated());
        verify(service).create(new BookingRequest(99L, 42L, 3));
    }

    @Test
    void anonymousCallsAre401AndOtherPeoplesBookingsAre403() throws Exception {
        MockMvc anonymous = MockMvcBuilders.webAppContextSetup(context).build();
        anonymous.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized());

        when(service.get(6L)).thenReturn(new BookingResponse(6L, 8L, 42L, 1, BigDecimal.TEN, BigDecimal.TEN,
                BookingStatus.PENDING_PAYMENT, null, Instant.now(), null));
        mockMvc.perform(get("/api/bookings/6")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/bookings/6/cancel")).andExpect(status().isForbidden());
        verify(service, never()).cancel(6L);
        mockMvc.perform(get("/api/bookings/6").header("X-User-Roles", "ADMIN")).andExpect(status().isOk());
    }

    @Test
    void cancelReturnsTheCancelledBooking() throws Exception {
        when(service.get(5L)).thenReturn(response(5L));
        when(service.cancel(5L)).thenReturn(new BookingResponse(5L, 7L, 42L, 3, new BigDecimal("150.00"),
                new BigDecimal("450.00"), BookingStatus.CANCELLED,
                com.ticketflow.bookingservice.entity.CancellationReason.CUSTOMER,
                Instant.parse("2026-01-01T00:00:00Z"), null));

        mockMvc.perform(post("/api/bookings/5/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancellationReason").value("CUSTOMER"));
    }

    @Test
    void cancellingAnAlreadyCancelledBookingIs409() throws Exception {
        when(service.get(5L)).thenReturn(response(5L));
        when(service.cancel(5L)).thenThrow(new com.ticketflow.bookingservice.exception.InvalidBookingStateException(
                5L, BookingStatus.CANCELLED, "cancelled"));

        mockMvc.perform(post("/api/bookings/5/cancel"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("booking 5 is CANCELLED, it cannot be cancelled"));
    }
}
