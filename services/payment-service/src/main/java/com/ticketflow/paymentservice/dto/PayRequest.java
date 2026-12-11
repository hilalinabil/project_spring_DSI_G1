package com.ticketflow.paymentservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Simulated card payment. NOTHING here is stored except the last 4 digits.
 * No amount: it is the booking's, known by the payment service.
 *
 * @param cardNumber 12-19 digits (spaces allowed), must pass the Luhn check
 * @param expiry     MM/YY, not in the past
 * @param cvc        3 or 4 digits
 */
public record PayRequest(
        @NotBlank @Size(max = 100) String cardHolder,
        @NotBlank @Pattern(regexp = "[0-9 ]{12,23}", message = "must be 12 to 19 digits") String cardNumber,
        @NotBlank @Pattern(regexp = "(0[1-9]|1[0-2])/[0-9]{2}", message = "must be MM/YY") String expiry,
        @NotBlank @Pattern(regexp = "[0-9]{3,4}", message = "must be 3 or 4 digits") String cvc) {

    @Override
    public String toString() {
        // Never log card data.
        return "PayRequest[cardHolder=***, cardNumber=***, expiry=***, cvc=***]";
    }
}
