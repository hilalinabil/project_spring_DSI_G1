package com.ticketflow.eventservice.service.impl;

import com.ticketflow.eventservice.dto.EventRequest;
import com.ticketflow.eventservice.dto.EventResponse;
import com.ticketflow.eventservice.dto.InternalEventResponse;
import com.ticketflow.eventservice.dto.PageResponse;
import com.ticketflow.eventservice.entity.Event;
import com.ticketflow.eventservice.entity.EventStatus;
import com.ticketflow.eventservice.entity.SeatReservation;
import com.ticketflow.eventservice.exception.EventNotFoundException;
import com.ticketflow.eventservice.exception.InvalidEventStateException;
import com.ticketflow.eventservice.exception.NotEnoughSeatsException;
import com.ticketflow.eventservice.exception.ReservationCancelledException;
import com.ticketflow.eventservice.exception.ReservationMismatchException;
import com.ticketflow.eventservice.mapper.EventMapper;
import com.ticketflow.eventservice.repository.EventRepository;
import com.ticketflow.eventservice.repository.SeatReservationRepository;
import com.ticketflow.eventservice.service.EventService;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class EventServiceImpl implements EventService {

    private static final Logger log = LoggerFactory.getLogger(EventServiceImpl.class);

    private final EventRepository repository;
    private final SeatReservationRepository reservations;
    private final EventMapper mapper;

    public EventServiceImpl(EventRepository repository, SeatReservationRepository reservations, EventMapper mapper) {
        this.repository = repository;
        this.reservations = reservations;
        this.mapper = mapper;
    }

    @Override
    public EventResponse create(EventRequest request) {
        return mapper.toResponse(repository.save(mapper.toEntity(request)));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EventResponse> listPublished(int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by("startDateTime", "id"));
        return mapper.toPageResponse(repository.findByStatus(EventStatus.PUBLISHED, pageable));
    }

    @Override
    @Transactional(readOnly = true)
    public EventResponse getPublished(Long id) {
        return repository.findByIdAndStatus(id, EventStatus.PUBLISHED)
                .map(mapper::toResponse)
                .orElseThrow(() -> new EventNotFoundException(id));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EventResponse> listByStatus(EventStatus status, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by("startDateTime", "id"));
        return mapper.toPageResponse(repository.findByStatus(status, pageable));
    }

    @Override
    @Transactional(readOnly = true)
    public EventResponse getAny(Long id) {
        return mapper.toResponse(find(id));
    }

    @Override
    public EventResponse publish(Long id) {
        Event event = find(id);
        event.publish();
        return mapper.toResponse(repository.saveAndFlush(event));
    }

    @Override
    public EventResponse close(Long id) {
        Event event = find(id);
        event.close();
        return mapper.toResponse(repository.saveAndFlush(event));
    }

    @Override
    @Transactional(readOnly = true)
    public InternalEventResponse getInternal(Long id) {
        return mapper.toInternalResponse(find(id));
    }

    @Override
    public InternalEventResponse reserveSeats(Long eventId, Long bookingId, int quantity) {
        Optional<SeatReservation> existing = reservations.findForUpdate(bookingId);
        if (existing.isPresent()) {
            SeatReservation reservation = existing.get();
            if (!reservation.isReserved()) {
                throw new ReservationCancelledException(bookingId);
            }
            if (!reservation.getEventId().equals(eventId) || reservation.getQuantity() != quantity) {
                throw new ReservationMismatchException(bookingId);
            }
            log.info("Reservation of booking {} already done (retried request): nothing reserved again", bookingId);
            return mapper.toInternalResponse(find(eventId));
        }
        if (repository.reserveSeats(eventId, quantity) == 1) {
            // saveAndFlush: a concurrent duplicate fails HERE (unique booking id),
            // rolling back the seat decrement with it.
            reservations.saveAndFlush(SeatReservation.reserved(bookingId, eventId, quantity));
            return mapper.toInternalResponse(find(eventId));
        }
        // 0 rows updated: explain why (the UPDATE itself already decided, nothing changed).
        Event event = find(eventId);
        if (event.getStatus() != EventStatus.PUBLISHED) {
            throw new InvalidEventStateException(
                    "event " + eventId + " is " + event.getStatus() + ", seats can only be reserved on a PUBLISHED event");
        }
        throw new NotEnoughSeatsException(eventId, quantity, event.getAvailableSeats());
    }

    @Override
    public boolean releaseBooking(Long bookingId, Long eventId) {
        Optional<SeatReservation> existing = reservations.findForUpdate(bookingId);
        if (existing.isEmpty()) {
            reservations.saveAndFlush(SeatReservation.releasedBeforeReservation(bookingId, eventId));
            log.info("Booking {} cancelled before any reservation: tombstone stored, nothing to release", bookingId);
            return false;
        }
        SeatReservation reservation = existing.get();
        if (!reservation.isReserved()) {
            log.info("Seats of booking {} already released: nothing to do", bookingId);
            return false;
        }
        // Mark it BEFORE the bulk update: releaseSeats flushes, then clears the
        // persistence context (a change made after it would be lost).
        reservation.release();
        repository.releaseSeats(reservation.getEventId(), reservation.getQuantity());
        log.info("Released {} seat(s) of event {} (booking {} cancelled)", reservation.getQuantity(),
                reservation.getEventId(), bookingId);
        return true;
    }

    private Event find(Long id) {
        return repository.findById(id).orElseThrow(() -> new EventNotFoundException(id));
    }
}
