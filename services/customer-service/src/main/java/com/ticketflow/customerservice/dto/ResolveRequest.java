package com.ticketflow.customerservice.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of POST /internal/customers/resolve, sent by the API gateway from the JWT claims. */
public record ResolveRequest(
        @NotBlank @Size(max = 64) String subject,
        @NotBlank @Email String email,
        @Size(max = 255) String firstName,
        @Size(max = 255) String lastName) {
}
