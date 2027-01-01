package com.ticketflow.bookingservice.controller;

import com.ticketflow.bookingservice.dto.BookingRequest;
import com.ticketflow.bookingservice.dto.BookingResponse;
import com.ticketflow.bookingservice.dto.PageResponse;
import com.ticketflow.bookingservice.service.BookingService;
import com.ticketflow.web.Caller;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/** Public API, routed by the gateway (/api/bookings/**). */
@RestController
@RequestMapping("/api/bookings")
public class BookingController {

    static final int MAX_PAGE_SIZE = 50;

    private final BookingService service;

    public BookingController(BookingService service) {
        this.service = service;
    }

    @PostMapping
    ResponseEntity<BookingResponse> create(Caller caller, @Valid @RequestBody BookingRequest request) {
        Long customerId = caller.isAdmin() && request.customerId() != null
                ? request.customerId()
                : caller.requireCustomerId();
        BookingResponse created = service.create(new BookingRequest(customerId, request.eventId(), request.quantity()));
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    /** Cancels a PENDING_PAYMENT or CONFIRMED booking (409 otherwise). Its owner or an ADMIN. */
    @PostMapping("/{id}/cancel")
    BookingResponse cancel(Caller caller, @PathVariable Long id) {
        caller.requireOwnerOrAdmin(service.get(id).customerId());
        return service.cancel(id);
    }

    @GetMapping("/{id}")
    BookingResponse get(Caller caller, @PathVariable Long id) {
        BookingResponse booking = service.get(id);
        caller.requireOwnerOrAdmin(booking.customerId());
        return booking;
    }

    /** The caller's bookings, newest first. An ADMIN names the customer. */
    @GetMapping
    PageResponse<BookingResponse> listByCustomer(
            Caller caller,
            @RequestParam(required = false) @Min(1) Long customerId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) int size) {
        return service.listByCustomer(caller.customerScope(customerId), page, size);
    }
}
