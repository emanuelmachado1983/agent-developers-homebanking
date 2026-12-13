package com.homebanking.fixeddeposits.domain;

/** The term is not one of the offered terms (422 TERM_NOT_OFFERED). */
public class TermNotOfferedException extends RuntimeException {

    public TermNotOfferedException() {
        super("TermNotOfferedException");
    }
}
