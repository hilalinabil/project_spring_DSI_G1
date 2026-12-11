package com.ticketflow.notificationservice.controller;

import com.ticketflow.notificationservice.dto.NotificationResponse;
import com.ticketflow.notificationservice.dto.PageResponse;
import com.ticketflow.notificationservice.service.NotificationService;
import com.ticketflow.web.Caller;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Public API, routed by the gateway (/api/notifications/**): the caller's notifications, newest first (an ADMIN names the customer). */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    static final int MAX_PAGE_SIZE = 50;

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    @GetMapping
    PageResponse<NotificationResponse> byCustomer(
            Caller caller,
            @RequestParam(required = false) @Min(1) Long customerId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) int size) {
        return service.byCustomer(caller.customerScope(customerId), page, size);
    }
}
