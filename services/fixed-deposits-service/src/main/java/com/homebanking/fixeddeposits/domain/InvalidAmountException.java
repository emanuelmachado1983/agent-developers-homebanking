package com.homebanking.fixeddeposits.domain;

/** An amount that breaks a money rule. The message is a short rule description and never contains the value. */
public class InvalidAmountException extends RuntimeException {

    public InvalidAmountException(String rule) {
        super(rule);
    }
}
