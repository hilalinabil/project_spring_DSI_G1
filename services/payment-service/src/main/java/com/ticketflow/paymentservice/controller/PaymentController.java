package com.ticketflow.paymentservice.controller;

import com.ticketflow.paymentservice.dto.PageResponse;
import com.ticketflow.paymentservice.dto.PayRequest;
import com.ticketflow.paymentservice.dto.PaymentResponse;
import com.ticketflow.paymentservice.service.PaymentService;
import com.ticketflow.web.Caller;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Public API, routed by the gateway (/api/payments/**). */
@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    static final int MAX_PAGE_SIZE = 50;

    private final PaymentService service;

    public PaymentController(PaymentService service) {
        this.service = service;
    }

    /** The payment of a booking: its owner or an ADMIN. */
    @GetMapping("/bookings/{bookingId}")
    PaymentResponse get(Caller caller, @PathVariable Long bookingId) {
        PaymentResponse payment = service.get(bookingId);
        caller.requireOwnerOrAdmin(payment.customerId());
        return payment;
    }

    /**
     * Pays a booking (its owner, or an ADMIN). 200 paid; 402 declined (retry
     * with another card); 409 not payable any more; 404 unknown.
     */
    @PostMapping("/bookings/{bookingId}/pay")
    PaymentResponse pay(Caller caller, @PathVariable Long bookingId, @Valid @RequestBody PayRequest request) {
        caller.requireOwnerOrAdmin(service.get(bookingId).customerId());
        return service.pay(bookingId, request);
    }

    /** The caller's payments, newest first. An ADMIN names the customer. */
    @GetMapping
    PageResponse<PaymentResponse> listByCustomer(
            Caller caller,
            @RequestParam(required = false) @Min(1) Long customerId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) int size) {
        return service.listByCustomer(caller.customerScope(customerId), page, size);
    }
}
