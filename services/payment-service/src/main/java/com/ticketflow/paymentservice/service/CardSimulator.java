package com.ticketflow.paymentservice.service;

import java.time.YearMonth;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * The (fake) bank. Deterministic, so demos and tests can choose the outcome:
 * <ul>
 *   <li>any card number passing the Luhn check is accepted, e.g. 4242 4242 4242 4242;</li>
 *   <li>a number ending in 0002 is declined ("insufficient funds"), e.g. 4000 0000 0000 0002;</li>
 *   <li>a number ending in 0069 is declined ("expired card"), e.g. 4000 0000 0000 0069;</li>
 *   <li>an expiry date in the past is declined.</li>
 * </ul>
 * A number failing the Luhn check is a client error (400), not a decline.
 */
@Component
public class CardSimulator {

    /** @return empty when accepted, otherwise the decline reason */
    public Optional<String> authorize(String digits, String expiry) {
        if (expired(expiry)) {
            return Optional.of("expired card");
        }
        if (digits.endsWith("0002")) {
            return Optional.of("insufficient funds");
        }
        if (digits.endsWith("0069")) {
            return Optional.of("expired card");
        }
        return Optional.empty();
    }

    public static String digits(String cardNumber) {
        return cardNumber.replace(" ", "");
    }

    public static boolean luhnValid(String digits) {
        if (digits.length() < 12 || digits.length() > 19 || !digits.chars().allMatch(Character::isDigit)) {
            return false;
        }
        int sum = 0;
        boolean doubleIt = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (doubleIt) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }

    private static boolean expired(String expiry) {
        String[] parts = expiry.split("/");
        YearMonth card = YearMonth.of(2000 + Integer.parseInt(parts[1]), Integer.parseInt(parts[0]));
        return card.isBefore(YearMonth.now());
    }
}
