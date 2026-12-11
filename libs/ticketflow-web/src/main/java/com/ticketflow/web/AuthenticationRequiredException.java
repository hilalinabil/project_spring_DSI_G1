package com.ticketflow.web;

/** 401: the request carries no identity (it did not come through the gateway with a valid token). */
public class AuthenticationRequiredException extends RuntimeException {

    public AuthenticationRequiredException() {
        super("authentication required");
    }
}
