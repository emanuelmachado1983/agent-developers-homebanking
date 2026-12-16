package com.homebanking.cards.domain;

/** Number of installments not offered (422 INSTALLMENTS_NOT_OFFERED). */
public class InstallmentsNotOfferedException extends RuntimeException {

    public InstallmentsNotOfferedException() {
        super("InstallmentsNotOfferedException");
    }
}
