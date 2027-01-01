package com.ticketflow.customerservice.controllers;

import com.ticketflow.customerservice.dto.CustomerResponse;
import com.ticketflow.customerservice.dto.ResolveRequest;
import com.ticketflow.customerservice.service.CustomerService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Service-to-service API, NOT routed by the gateway (reachable only inside the
 * Docker network): booking-service checks that a customer exists; the gateway
 * maps a Keycloak user to its customer.
 */
@RestController
@RequestMapping("/internal/customers")
public class InternalCustomerController {

    private final CustomerService service;

    public InternalCustomerController(CustomerService service) {
        this.service = service;
    }

    @GetMapping("/{id}")
    CustomerResponse get(@PathVariable Long id) {
        return CustomerResponse.from(service.get(id));
    }

    /** The customer of a Keycloak user, created on first use. */
    @PostMapping("/resolve")
    CustomerResponse resolve(@Valid @RequestBody ResolveRequest request) {
        return CustomerResponse.from(service.resolve(request));
    }
}
