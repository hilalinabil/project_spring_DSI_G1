package com.ticketflow.messaging.kafka;

/**
 * A message that can never be processed (unreadable JSON, missing envelope
 * fields, unexpected type). Not retried: it goes straight to the dead-letter topic.
 */
public class InvalidMessageException extends RuntimeException {

    public InvalidMessageException(String message) {
        super(message);
    }

    public InvalidMessageException(String message, Throwable cause) {
        super(message, cause);
    }
}
