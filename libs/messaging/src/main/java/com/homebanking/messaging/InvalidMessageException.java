package com.homebanking.messaging;

/**
 * A message that can never be processed (missing or invalid fields, unknown saga, ...). It is not retryable: the
 * message goes straight to {@code <topic>-dlt}. Never use it for business rejections, which are replies.
 */
public class InvalidMessageException extends RuntimeException {

    public InvalidMessageException(String message) {
        super(message);
    }

    public InvalidMessageException(String message, Throwable cause) {
        super(message, cause);
    }
}
