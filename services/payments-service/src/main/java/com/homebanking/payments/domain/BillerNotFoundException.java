package com.homebanking.payments.domain;

/** The biller is not in the catalog (422 BILLER_NOT_FOUND). */
public class BillerNotFoundException extends RuntimeException {

    public BillerNotFoundException() {
        super("BillerNotFoundException");
    }
}
