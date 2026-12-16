package com.homebanking.cards.domain;

/** No statement or nothing outstanding (422 NOTHING_TO_PAY). */
public class NothingToPayException extends RuntimeException {

    public NothingToPayException() {
        super("NothingToPayException");
    }
}
