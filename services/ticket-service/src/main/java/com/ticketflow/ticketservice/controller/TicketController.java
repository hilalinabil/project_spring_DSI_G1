package com.ticketflow.ticketservice.controller;

import com.ticketflow.ticketservice.dto.PageResponse;
import com.ticketflow.ticketservice.dto.TicketResponse;
import com.ticketflow.ticketservice.service.TicketService;
import com.ticketflow.web.Caller;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Public API, routed by the gateway (/api/tickets/**). */
@RestController
@RequestMapping("/api/tickets")
public class TicketController {

    static final int MAX_PAGE_SIZE = 50;
    private static final String CODE = "[A-Za-z0-9]{12}";

    private final TicketService service;

    public TicketController(TicketService service) {
        this.service = service;
    }

    /** The tickets of one booking (empty until the booking is paid): its owner, STAFF or an ADMIN. */
    @GetMapping(params = "bookingId")
    List<TicketResponse> byBooking(Caller caller, @RequestParam @Min(1) Long bookingId) {
        caller.requireAuthenticated();
        List<TicketResponse> tickets = service.byBooking(bookingId);
        if (!tickets.isEmpty() && !canSeeAnyTicket(caller)) {
            caller.requireOwnerOrAdmin(tickets.getFirst().customerId());
        }
        return tickets;
    }

    /** The caller's tickets, newest first. An ADMIN names the customer. */
    @GetMapping
    PageResponse<TicketResponse> byCustomer(
            Caller caller,
            @RequestParam(required = false) @Min(1) Long customerId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) int size) {
        return service.byCustomer(caller.customerScope(customerId), page, size);
    }

    /** Its owner, STAFF (at the door) or an ADMIN. */
    @GetMapping("/{code}")
    TicketResponse get(Caller caller, @PathVariable @Pattern(regexp = CODE) String code) {
        caller.requireAuthenticated();
        TicketResponse ticket = service.get(code);
        if (!canSeeAnyTicket(caller)) {
            caller.requireOwnerOrAdmin(ticket.customerId());
        }
        return ticket;
    }

    /** At the venue (STAFF or ADMIN): VALID -> USED. 409 if already used or void. */
    @PostMapping("/{code}/check-in")
    TicketResponse checkIn(Caller caller, @PathVariable @Pattern(regexp = CODE) String code) {
        caller.requireAnyRole(Caller.STAFF, Caller.ADMIN);
        return service.checkIn(code);
    }

    private static boolean canSeeAnyTicket(Caller caller) {
        return caller.hasRole(Caller.STAFF) || caller.isAdmin();
    }
}
