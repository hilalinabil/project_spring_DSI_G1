package com.ticketflow.bookingservice.service;

import com.ticketflow.bookingservice.dto.BookingRequest;
import com.ticketflow.bookingservice.dto.BookingResponse;
import com.ticketflow.bookingservice.dto.PageResponse;

public interface BookingService {

    /**
     * Books seats: the customer must exist (404), the event must exist (404) and be
     * PUBLISHED (409), and enough seats must be left (409). 503 if a dependency is down.
     * The new booking is PENDING_PAYMENT until it is paid, cancelled or expires.
     */
    BookingResponse create(BookingRequest request);

    /**
     * Customer cancellation of a PENDING_PAYMENT or CONFIRMED booking (409
     * otherwise). Seats are released and the payment cancelled or refunded
     * asynchronously (BookingCancelled).
     */
    BookingResponse cancel(Long id);

    /** @throws com.ticketflow.bookingservice.exception.BookingNotFoundException if missing */
    BookingResponse get(Long id);

    /** Bookings of one customer, newest first. */
    PageResponse<BookingResponse> listByCustomer(Long customerId, int page, int size);
}
