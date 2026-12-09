package com.homebanking.transfers.domain;

/** Source and destination are the same account (422 SAME_ACCOUNT). */
public class SameAccountException extends RuntimeException {

    public SameAccountException() {
        super("SameAccountException");
    }
}
