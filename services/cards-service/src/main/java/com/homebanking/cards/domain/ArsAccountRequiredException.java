package com.homebanking.cards.domain;

/** The caller owns no ARS account (422 ARS_ACCOUNT_REQUIRED). */
public class ArsAccountRequiredException extends RuntimeException {

    public ArsAccountRequiredException() {
        super("ArsAccountRequiredException");
    }
}
