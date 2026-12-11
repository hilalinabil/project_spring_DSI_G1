package com.ticketflow.bookingservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ticketflow.bookingservice.client.CustomerClient;
import com.ticketflow.bookingservice.client.EventClient;
import com.ticketflow.bookingservice.client.dto.CustomerResponse;
import com.ticketflow.bookingservice.client.dto.EventResponse;
import com.ticketflow.bookingservice.client.dto.SeatsRequest;
import com.ticketflow.bookingservice.config.BookingProperties;
import com.ticketflow.bookingservice.dto.BookingRequest;
import com.ticketflow.bookingservice.dto.BookingResponse;
import com.ticketflow.bookingservice.entity.Booking;
import com.ticketflow.bookingservice.entity.BookingStatus;
import com.ticketflow.bookingservice.entity.CancellationReason;
import com.ticketflow.bookingservice.exception.BookingNotFoundException;
import com.ticketflow.bookingservice.exception.CustomerNotFoundException;
import com.ticketflow.bookingservice.exception.EventNotBookableException;
import com.ticketflow.bookingservice.exception.EventNotFoundException;
import com.ticketflow.bookingservice.exception.NotEnoughSeatsException;
import com.ticketflow.bookingservice.exception.RemoteConflictException;
import com.ticketflow.bookingservice.exception.RemoteNotFoundException;
import com.ticketflow.bookingservice.exception.ServiceUnavailableException;
import com.ticketflow.bookingservice.mapper.BookingMapper;
import com.ticketflow.bookingservice.repository.BookingRepository;
import com.ticketflow.bookingservice.service.impl.BookingServiceImpl;
import feign.Request;
import feign.RetryableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cloud.client.circuitbreaker.NoFallbackAvailableException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;

/** The creation saga with mocked remote services and transitions. */
@ExtendWith(MockitoExtension.class)
class BookingServiceImplTest {

    private static final long CUSTOMER_ID = 7L;
    private static final long EVENT_ID = 42L;
    private static final long BOOKING_ID = 55L;
    private static final BookingRequest REQUEST = new BookingRequest(CUSTOMER_ID, EVENT_ID, 3);
    private static final SeatsRequest SEATS = new SeatsRequest(BOOKING_ID, 3);

    @Mock
    BookingRepository repository;
    @Mock
    BookingTransitions transitions;
    @Mock
    EventClient eventClient;
    @Mock
    CustomerClient customerClient;

    BookingServiceImpl service;

    @BeforeEach
    void setUp() {
        BookingProperties properties = new BookingProperties(Duration.ofMinutes(15), Duration.ofMinutes(2), Duration.ofMinutes(2), 2,
                Duration.ZERO);
        service = new BookingServiceImpl(repository, transitions, new BookingMapper(), eventClient, customerClient,
                properties);
    }

    private static EventResponse event(String status, int availableSeats) {
        return new EventResponse(EVENT_ID, status, availableSeats, new BigDecimal("150.00"));
    }

    private static Booking booking(BookingStatus status) {
        Booking booking = new Booking(CUSTOMER_ID, EVENT_ID, 3, new BigDecimal("150.00"));
        ReflectionTestUtils.setField(booking, "id", BOOKING_ID);
        if (status == BookingStatus.PENDING_PAYMENT) {
            booking.awaitPayment(Instant.now().plusSeconds(900));
        }
        return booking;
    }

    private static RetryableException connectionRefused() {
        Request request = Request.create(Request.HttpMethod.GET, "http://event-service/internal/events/42",
                Map.of(), null, StandardCharsets.UTF_8, null);
        return new RetryableException(-1, "Connection refused", Request.HttpMethod.GET, (Long) null, request);
    }

    /** What a Feign client throws when its circuit breaker is OPEN (no Feign fallback). */
    private static NoFallbackAvailableException circuitOpen(String service) {
        return new NoFallbackAvailableException("No fallback available.",
                CallNotPermittedException.createCallNotPermittedException(CircuitBreaker.ofDefaults(service)));
    }

    private static NoFallbackAvailableException wrapped(Throwable cause) {
        return new NoFallbackAvailableException("No fallback available.", cause);
    }

    private void customerAndEventOk() {
        when(customerClient.getCustomer(CUSTOMER_ID)).thenReturn(new CustomerResponse(CUSTOMER_ID));
        when(eventClient.getEvent(EVENT_ID)).thenReturn(event("PUBLISHED", 100));
        when(transitions.startReserving(CUSTOMER_ID, EVENT_ID, 3, new BigDecimal("150.00")))
                .thenReturn(booking(BookingStatus.RESERVING));
    }

    @Test
    void happyPathReservesWithTheBookingIdThenWaitsForPayment() {
        customerAndEventOk();
        when(eventClient.reserveSeats(EVENT_ID, SEATS)).thenReturn(event("PUBLISHED", 97));
        when(transitions.awaitPayment(BOOKING_ID)).thenReturn(booking(BookingStatus.PENDING_PAYMENT));

        BookingResponse response = service.create(REQUEST);

        assertThat(response.id()).isEqualTo(BOOKING_ID);
        assertThat(response.status()).isEqualTo(BookingStatus.PENDING_PAYMENT);
        assertThat(response.totalPrice()).isEqualByComparingTo("450.00");
        assertThat(response.expiresAt()).isNotNull();
        var order = org.mockito.Mockito.inOrder(transitions, eventClient);
        order.verify(transitions).startReserving(CUSTOMER_ID, EVENT_ID, 3, new BigDecimal("150.00"));
        order.verify(eventClient).reserveSeats(EVENT_ID, SEATS);
        order.verify(transitions).awaitPayment(BOOKING_ID);
        verify(transitions, never()).cancel(anyLong(), any());
    }

    @Test
    void unknownCustomerIs404AndNothingIsCreated() {
        when(customerClient.getCustomer(CUSTOMER_ID)).thenThrow(new RemoteNotFoundException("customer-service"));

        assertThatThrownBy(() -> service.create(REQUEST)).isInstanceOf(CustomerNotFoundException.class);
        verifyNoInteractions(eventClient, transitions);
    }

    @Test
    void unknownEventIs404AndNothingIsCreated() {
        when(customerClient.getCustomer(CUSTOMER_ID)).thenReturn(new CustomerResponse(CUSTOMER_ID));
        when(eventClient.getEvent(EVENT_ID)).thenThrow(new RemoteNotFoundException("event-service"));

        assertThatThrownBy(() -> service.create(REQUEST)).isInstanceOf(EventNotFoundException.class);
        verifyNoInteractions(transitions);
    }

    @Test
    void draftEventIs409AndNothingIsCreated() {
        when(customerClient.getCustomer(CUSTOMER_ID)).thenReturn(new CustomerResponse(CUSTOMER_ID));
        when(eventClient.getEvent(EVENT_ID)).thenReturn(event("DRAFT", 100));

        assertThatThrownBy(() -> service.create(REQUEST))
                .isInstanceOf(EventNotBookableException.class).hasMessageContaining("DRAFT");
        verifyNoInteractions(transitions);
    }

    @Test
    void refusedReservationCancelsTheBookingAndIsNotEnoughSeats() {
        customerAndEventOk();
        when(eventClient.reserveSeats(EVENT_ID, SEATS)).thenThrow(new RemoteConflictException("event-service"));

        assertThatThrownBy(() -> service.create(REQUEST)).isInstanceOf(NotEnoughSeatsException.class);
        verify(transitions).cancel(BOOKING_ID, CancellationReason.RESERVATION_REFUSED);
        verify(transitions, never()).awaitPayment(anyLong());
    }

    @Test
    void refusalBecauseTheEventClosedMeanwhileSaysSo() {
        customerAndEventOk();
        when(eventClient.getEvent(EVENT_ID)).thenReturn(event("PUBLISHED", 100), event("CLOSED", 100));
        when(eventClient.reserveSeats(EVENT_ID, SEATS)).thenThrow(new RemoteConflictException("event-service"));

        assertThatThrownBy(() -> service.create(REQUEST))
                .isInstanceOf(EventNotBookableException.class).hasMessageContaining("CLOSED");
    }

    @Test
    void refusalFallsBackToNotEnoughSeatsWhenTheEventCannotBeReRead() {
        customerAndEventOk();
        when(eventClient.getEvent(EVENT_ID)).thenReturn(event("PUBLISHED", 2)).thenThrow(connectionRefused());
        when(eventClient.reserveSeats(EVENT_ID, SEATS)).thenThrow(new RemoteConflictException("event-service"));

        assertThatThrownBy(() -> service.create(REQUEST)).isInstanceOf(NotEnoughSeatsException.class);
    }

    @Test
    void reservationIsRetriedOnceOnATechnicalFailureWithTheSameBookingId() {
        customerAndEventOk();
        when(eventClient.reserveSeats(EVENT_ID, SEATS))
                .thenThrow(wrapped(connectionRefused()))
                .thenReturn(event("PUBLISHED", 97));
        when(transitions.awaitPayment(BOOKING_ID)).thenReturn(booking(BookingStatus.PENDING_PAYMENT));

        assertThat(service.create(REQUEST).status()).isEqualTo(BookingStatus.PENDING_PAYMENT);
        verify(eventClient, times(2)).reserveSeats(EVENT_ID, SEATS);
    }

    @Test
    void reservationWithUnknownOutcomeCancelsTheBookingSoSeatsAreReleasedAndIs503() {
        customerAndEventOk();
        when(eventClient.reserveSeats(EVENT_ID, SEATS)).thenThrow(wrapped(connectionRefused()));

        assertThatThrownBy(() -> service.create(REQUEST)).isInstanceOf(ServiceUnavailableException.class);
        verify(eventClient, times(2)).reserveSeats(EVENT_ID, SEATS);
        verify(transitions).cancel(BOOKING_ID, CancellationReason.RESERVATION_FAILED);
    }

    @Test
    void openCircuitIsNotRetried() {
        customerAndEventOk();
        when(eventClient.reserveSeats(EVENT_ID, SEATS)).thenThrow(circuitOpen("event-service"));

        assertThatThrownBy(() -> service.create(REQUEST))
                .isInstanceOf(ServiceUnavailableException.class).hasMessageContaining("circuit breaker open");
        verify(eventClient, times(1)).reserveSeats(EVENT_ID, SEATS);
        verify(transitions).cancel(BOOKING_ID, CancellationReason.RESERVATION_FAILED);
    }

    @Test
    void customerServiceDownIs503AfterOneRetryAndNothingIsCreated() {
        when(customerClient.getCustomer(CUSTOMER_ID)).thenThrow(wrapped(connectionRefused()));

        assertThatThrownBy(() -> service.create(REQUEST)).isInstanceOf(ServiceUnavailableException.class);
        verify(customerClient, times(2)).getCustomer(CUSTOMER_ID);
        verifyNoInteractions(eventClient, transitions);
    }

    @Test
    void businessAnswersWrappedByTheCircuitBreakerKeepTheirMeaning() {
        when(customerClient.getCustomer(CUSTOMER_ID)).thenThrow(wrapped(new RemoteNotFoundException("customer-service")));

        assertThatThrownBy(() -> service.create(REQUEST)).isInstanceOf(CustomerNotFoundException.class);
        verify(customerClient, times(1)).getCustomer(CUSTOMER_ID);
    }

    @Test
    void failureAfterTheReservationCancelsTheBookingAndKeepsTheOriginalError() {
        customerAndEventOk();
        when(eventClient.reserveSeats(EVENT_ID, SEATS)).thenReturn(event("PUBLISHED", 97));
        DataAccessResourceFailureException dbDown = new DataAccessResourceFailureException("db down");
        when(transitions.awaitPayment(BOOKING_ID)).thenThrow(dbDown);
        doThrow(new DataAccessResourceFailureException("still down")).when(transitions)
                .cancel(BOOKING_ID, CancellationReason.RESERVATION_FAILED);

        // The cancel failing too is logged: the expiry job cancels the stuck RESERVING booking later.
        assertThatThrownBy(() -> service.create(REQUEST)).isSameAs(dbDown);
    }

    @Test
    void customerCancellationGoesThroughTheTransitions() {
        Booking cancelled = booking(BookingStatus.PENDING_PAYMENT);
        cancelled.cancel(CancellationReason.CUSTOMER);
        when(transitions.cancel(BOOKING_ID, CancellationReason.CUSTOMER)).thenReturn(cancelled);

        BookingResponse response = service.cancel(BOOKING_ID);

        assertThat(response.status()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(response.cancellationReason()).isEqualTo(CancellationReason.CUSTOMER);
    }

    @Test
    void getUnknownBookingThrowsNotFound() {
        when(repository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(99L)).isInstanceOf(BookingNotFoundException.class);
    }
}
