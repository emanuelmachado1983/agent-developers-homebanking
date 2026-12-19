package com.homebanking.cards.domain;

/** Merchant not in the catalog (422 MERCHANT_NOT_FOUND). */
public class MerchantNotFoundException extends RuntimeException {

    public MerchantNotFoundException() {
        super("MerchantNotFoundException");
    }
}
