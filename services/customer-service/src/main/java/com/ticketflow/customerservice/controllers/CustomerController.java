package com.ticketflow.customerservice.controllers;

import com.ticketflow.customerservice.dto.CustomerRequest;
import com.ticketflow.customerservice.dto.CustomerResponse;
import com.ticketflow.customerservice.dto.PageResponse;
import com.ticketflow.customerservice.service.CustomerService;
import com.ticketflow.web.Caller;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * Public API, routed by the gateway (/api/customers/**). A customer sees and
 * edits their own profile (/me, or their own id); listing, creating and
 * deleting customers is for ADMINs. Identity: {@link Caller} (gateway headers).
 */
@RestController
@RequestMapping("/api/customers")
public class CustomerController {

    static final int MAX_PAGE_SIZE = 50;

    private final CustomerService service;

    public CustomerController(CustomerService service) {
        this.service = service;
    }

    @GetMapping("/me")
    CustomerResponse me(Caller caller) {
        return CustomerResponse.from(service.get(caller.requireCustomerId()));
    }

    @PutMapping("/me")
    CustomerResponse updateMe(Caller caller, @Valid @RequestBody CustomerRequest request) {
        return CustomerResponse.from(service.update(caller.requireCustomerId(), request));
    }

    @PostMapping
    ResponseEntity<CustomerResponse> create(Caller caller, @Valid @RequestBody CustomerRequest request) {
        caller.requireAnyRole(Caller.ADMIN);
        CustomerResponse created = CustomerResponse.from(service.create(request));
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping("/{id}")
    CustomerResponse get(Caller caller, @PathVariable Long id) {
        caller.requireOwnerOrAdmin(id);
        return CustomerResponse.from(service.get(id));
    }

    @GetMapping
    PageResponse<CustomerResponse> list(
            Caller caller,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) int size) {
        caller.requireAnyRole(Caller.ADMIN);
        return PageResponse.from(service.list(page, size).map(CustomerResponse::from));
    }

    @PutMapping("/{id}")
    CustomerResponse update(Caller caller, @PathVariable Long id, @Valid @RequestBody CustomerRequest request) {
        caller.requireOwnerOrAdmin(id);
        return CustomerResponse.from(service.update(id, request));
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(Caller caller, @PathVariable Long id) {
        caller.requireAnyRole(Caller.ADMIN);
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
