package com.ticketflow.web;

/** 400 raised by the caller checks (e.g. an ADMIN listing without naming a customer). */
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
