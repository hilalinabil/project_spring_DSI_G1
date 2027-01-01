package com.ticketflow.bookingservice.service.impl;

import com.ticketflow.bookingservice.client.CustomerClient;
import com.ticketflow.bookingservice.client.EventClient;
import com.ticketflow.bookingservice.client.dto.EventResponse;
import com.ticketflow.bookingservice.client.dto.SeatsRequest;
import com.ticketflow.bookingservice.config.BookingProperties;
import com.ticketflow.bookingservice.dto.BookingRequest;
import com.ticketflow.bookingservice.dto.BookingResponse;
import com.ticketflow.bookingservice.dto.PageResponse;
import com.ticketflow.bookingservice.entity.Booking;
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
import com.ticketflow.bookingservice.service.BookingService;
import com.ticketflow.bookingservice.service.BookingTransitions;
import feign.RetryableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.circuitbreaker.NoFallbackAvailableException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Booking creation is a small saga across two services:
 * <ol>
 *   <li>check the customer and the event (Feign, read-only);</li>
 *   <li>save the booking as RESERVING (local transaction): its id now exists;</li>
 *   <li>reserve the seats on event-service, keyed by that booking id
 *       (idempotent, so it can be retried);</li>
 *   <li>success: PENDING_PAYMENT + BookingCreated (one local transaction, outbox);<br>
 *       failure: CANCELLED + BookingCancelled (one local transaction, outbox):
 *       event-service releases whatever it may hold for that booking id, so a
 *       reservation that timed out AFTER succeeding never leaks seats.</li>
 * </ol>
 * No compensation is sent over HTTP any more, so an OPEN circuit can no longer
 * block it: it is a Kafka message, delivered when event-service is back. A
 * crash between two steps leaves the booking RESERVING; the expiry job cancels
 * it (same message, same release).
 * <p>
 * This method itself is NOT transactional: it makes HTTP calls, and a
 * transaction would hold a database connection during them. Each step is its
 * own short transaction in {@link BookingTransitions}.
 */
@Service
public class BookingServiceImpl implements BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingServiceImpl.class);

    static final String CUSTOMER_SERVICE = "customer-service";
    static final String EVENT_SERVICE = "event-service";

    private final BookingRepository repository;
    private final BookingTransitions transitions;
    private final BookingMapper mapper;
    private final EventClient eventClient;
    private final CustomerClient customerClient;
    private final BookingProperties properties;

    public BookingServiceImpl(BookingRepository repository, BookingTransitions transitions, BookingMapper mapper,
                              EventClient eventClient, CustomerClient customerClient, BookingProperties properties) {
        this.repository = repository;
        this.transitions = transitions;
        this.mapper = mapper;
        this.eventClient = eventClient;
        this.customerClient = customerClient;
        this.properties = properties;
    }

    @Override
    public BookingResponse create(BookingRequest request) {
        Long customerId = request.customerId();
        Long eventId = request.eventId();
        int quantity = request.quantity();

        // 1. The customer must exist, the event must exist and be PUBLISHED.
        try {
            remote(CUSTOMER_SERVICE, () -> customerClient.getCustomer(customerId));
        } catch (RemoteNotFoundException e) {
            throw new CustomerNotFoundException(customerId);
        }
        EventResponse event;
        try {
            event = remote(EVENT_SERVICE, () -> eventClient.getEvent(eventId));
        } catch (RemoteNotFoundException e) {
            throw new EventNotFoundException(eventId);
        }
        if (!event.isPublished()) {
            throw new EventNotBookableException(eventId, event.status());
        }

        // 2. The booking exists before the reservation: its id is the idempotency key.
        Booking booking = transitions.startReserving(customerId, eventId, quantity, event.price());
        Long bookingId = booking.getId();

        // 3. Reserve (retried on technical failures: same booking id, reserved once).
        try {
            remote(EVENT_SERVICE, () -> eventClient.reserveSeats(eventId, new SeatsRequest(bookingId, quantity)));
        } catch (RemoteConflictException e) {
            cancelQuietly(bookingId, CancellationReason.RESERVATION_REFUSED);
            throw reservationRefused(eventId, quantity);
        } catch (RemoteNotFoundException e) {
            cancelQuietly(bookingId, CancellationReason.RESERVATION_REFUSED);
            throw new EventNotFoundException(eventId);
        } catch (RuntimeException technical) {
            // Outcome unknown: the seats may or may not be held. Cancelling
            // releases them if they are (event-service, keyed by booking id).
            cancelQuietly(bookingId, CancellationReason.RESERVATION_FAILED);
            throw technical;
        }

        // 4. Seats held: wait for payment, announce it.
        try {
            return mapper.toResponse(transitions.awaitPayment(bookingId));
        } catch (RuntimeException saveFailure) {
            cancelQuietly(bookingId, CancellationReason.RESERVATION_FAILED);
            throw saveFailure;
        }
    }

    /**
     * Never hides the original failure. If the cancellation cannot be saved
     * either (database down), the booking stays RESERVING and the expiry job
     * cancels it later: the seats are released then.
     */
    private void cancelQuietly(Long bookingId, CancellationReason reason) {
        try {
            transitions.cancel(bookingId, reason);
        } catch (RuntimeException e) {
            log.error("Booking {} could not be cancelled now ({}): left RESERVING, the expiry job will cancel it "
                    + "and release its seats", bookingId, e.toString());
        }
    }

    /**
     * event-service answers 409 to a reservation for two reasons: the event is
     * not PUBLISHED any more (closed since step 1) or there are not enough seats.
     * Re-read the event to tell them apart. This extra call only happens on a
     * refusal; if it fails too, fall back to "not enough seats" (the most likely
     * cause) rather than turning a business answer into a 503.
     */
    private RuntimeException reservationRefused(Long eventId, int quantity) {
        try {
            EventResponse current = remote(EVENT_SERVICE, () -> eventClient.getEvent(eventId));
            if (!current.isPublished()) {
                return new EventNotBookableException(eventId, current.status());
            }
        } catch (RuntimeException lookupFailure) {
            log.debug("Could not re-read event {} after a refused reservation: {}", eventId,
                    lookupFailure.toString());
        }
        return new NotEnoughSeatsException(eventId, quantity);
    }

    @Override
    public BookingResponse cancel(Long id) {
        return mapper.toResponse(transitions.cancel(id, CancellationReason.CUSTOMER));
    }

    @Override
    @Transactional(readOnly = true)
    public BookingResponse get(Long id) {
        return repository.findById(id)
                .map(mapper::toResponse)
                .orElseThrow(() -> new BookingNotFoundException(id));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<BookingResponse> listByCustomer(Long customerId, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        return mapper.toPageResponse(repository.findByCustomerId(customerId, pageable));
    }

    /**
     * Every Feign call runs inside the client's circuit breaker (one per client,
     * see FeignCircuitBreakerConfig), and is attempted up to
     * {@code ticketflow.booking.remote-attempts} times. Only idempotent calls go
     * through here (GETs, and the reservation keyed by booking id).
     * <p>
     * Retried: connection refused / timeouts (RetryableException), 5xx and
     * time-limiter timeouts. Never retried: an OPEN circuit (fail fast, the
     * service is known to be down) and business answers (404 / 409).
     */
    private <T> T remote(String service, Supplier<T> call) {
        int attempts = Math.max(1, properties.remoteAttempts());
        for (int attempt = 1; ; attempt++) {
            try {
                return once(service, call);
            } catch (ServiceUnavailableException e) {
                if (e.isCircuitOpen() || attempt >= attempts) {
                    throw e;
                }
                log.warn("{} call failed (attempt {}/{}), retrying in {}: {}", service, attempt, attempts,
                        properties.retryBackoff(), e.getMessage());
                pause();
            }
        }
    }

    private void pause() {
        try {
            Thread.sleep(properties.retryBackoff().toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * With no Feign fallback, Spring Cloud wraps whatever went wrong in a
     * NoFallbackAvailableException: unwrap it so the callers see our own
     * exceptions, then translate the technical ones to 503.
     */
    private static <T> T once(String service, Supplier<T> call) {
        try {
            return call.get();
        } catch (NoFallbackAvailableException e) {
            throw translate(service, e.getCause() != null ? e.getCause() : e);
        } catch (RuntimeException e) {
            throw translate(service, e);
        }
    }

    private static RuntimeException translate(String service, Throwable failure) {
        if (failure instanceof CallNotPermittedException) {
            return ServiceUnavailableException.circuitOpen(service, failure);
        }
        if (failure instanceof RetryableException || failure instanceof TimeoutException) {
            return new ServiceUnavailableException(service, failure);
        }
        if (failure instanceof RuntimeException runtime) {
            return runtime;
        }
        return new IllegalStateException(service + " call failed", failure);
    }
}
