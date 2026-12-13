package com.homebanking.fixeddeposits.domain;

/** Unknown fixed deposit, or one that belongs to another user (404 FIXED_DEPOSIT_NOT_FOUND, identical). */
public class FixedDepositNotFoundException extends RuntimeException {

    public FixedDepositNotFoundException() {
        super("FixedDepositNotFoundException");
    }
}
