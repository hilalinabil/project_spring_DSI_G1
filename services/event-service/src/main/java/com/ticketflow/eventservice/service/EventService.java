package com.ticketflow.eventservice.service;

import com.ticketflow.eventservice.dto.EventRequest;
import com.ticketflow.eventservice.dto.EventResponse;
import com.ticketflow.eventservice.dto.InternalEventResponse;
import com.ticketflow.eventservice.dto.PageResponse;
import com.ticketflow.eventservice.entity.EventStatus;

public interface EventService {

    /** Creates a DRAFT event with availableSeats = capacity. */
    EventResponse create(EventRequest request);

    /** PUBLISHED events only. */
    PageResponse<EventResponse> listPublished(int page, int size);

    /** @throws com.ticketflow.eventservice.exception.EventNotFoundException if missing or not PUBLISHED */
    EventResponse getPublished(Long id);

    /** Any status (catalogue management, ADMIN). */
    PageResponse<EventResponse> listByStatus(EventStatus status, int page, int size);

    /** Any event, whatever its status (ADMIN). */
    EventResponse getAny(Long id);

    /** DRAFT -> PUBLISHED, otherwise 409. */
    EventResponse publish(Long id);

    /** PUBLISHED -> CLOSED, otherwise 409. */
    EventResponse close(Long id);

    /** Internal view of any event, whatever its status (404 if unknown). */
    InternalEventResponse getInternal(Long id);

    /**
     * Atomically reserves seats for one booking. Idempotent on the booking id: a
     * repeated call returns the current state without reserving again.
     * 404 unknown event; 409 not PUBLISHED, not enough seats, booking already
     * cancelled, or a different reservation for the same booking.
     */
    InternalEventResponse reserveSeats(Long eventId, Long bookingId, int quantity);

    /**
     * Gives back the seats of a cancelled booking (never above capacity).
     * Idempotent: seats go back at most once. Without a reservation, stores a
     * tombstone so a late reservation of that booking is refused.
     *
     * @return true if seats were given back by this call
     */
    boolean releaseBooking(Long bookingId, Long eventId);
}
