package com.ticketflow.bookingservice.exception;

/** A dependency is down, unreachable, too slow, failing, or its circuit is OPEN (503). */
public class ServiceUnavailableException extends RuntimeException {

    public ServiceUnavailableException(String service) {
        this(service, null);
    }

    public ServiceUnavailableException(String service, Throwable cause) {
        this(service + " is unavailable, try again later", cause, false);
    }

    private final boolean circuitOpen;

    private ServiceUnavailableException(String message, Throwable cause, boolean circuitOpen) {
        super(message, cause);
        this.circuitOpen = circuitOpen;
    }

    /** The call was rejected by an OPEN circuit breaker: no request was sent. */
    public static ServiceUnavailableException circuitOpen(String service, Throwable cause) {
        return new ServiceUnavailableException(
                service + " is unavailable (circuit breaker open), try again later", cause, true);
    }

    /** True when no request was sent at all (OPEN circuit): retrying now is pointless. */
    public boolean isCircuitOpen() {
        return circuitOpen;
    }
}
