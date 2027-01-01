package com.ticketflow.customerservice.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.customerservice.exceptions.ApiExceptionHandler;
import com.ticketflow.customerservice.service.CustomerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Two concurrent requests with the same email both pass existsByEmail; the
 * database's unique constraint rejects the second. That must be a 409, not a 500.
 */
class DuplicateEmailRaceTest {

    private static final String BODY = """
            {"firstName":"John","lastName":"Doe","email":"john@example.com"}
            """;

    CustomerService service;
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(CustomerService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new CustomerController(service))
                .setControllerAdvice(new ApiExceptionHandler())
                .setCustomArgumentResolvers(new com.ticketflow.web.CallerArgumentResolver())
                // An ADMIN (identity headers as forwarded by the gateway).
                .defaultRequest(post("/").header("X-User-Id", "admin-sub").header("X-Customer-Id", "99")
                        .header("X-User-Roles", "ADMIN"))
                .build();
    }

    @Test
    void uniqueConstraintViolationOnCreateIs409() throws Exception {
        when(service.create(any())).thenThrow(new DataIntegrityViolationException("Duplicate entry"));

        mockMvc.perform(post("/api/customers").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("a customer with this email already exists"));
    }

    @Test
    void uniqueConstraintViolationOnUpdateIs409() throws Exception {
        when(service.update(eq(1L), any())).thenThrow(new DataIntegrityViolationException("Duplicate entry"));

        mockMvc.perform(put("/api/customers/1").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict());
    }
}
