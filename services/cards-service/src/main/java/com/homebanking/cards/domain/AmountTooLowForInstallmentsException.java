package com.homebanking.cards.domain;

/** A purchase in n > 1 installments below n x 1.00 (422 AMOUNT_TOO_LOW_FOR_INSTALLMENTS). */
public class AmountTooLowForInstallmentsException extends RuntimeException {

    public AmountTooLowForInstallmentsException() {
        super("AmountTooLowForInstallmentsException");
    }
}
