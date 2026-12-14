package com.homebanking.payments.domain;

/** The customer reference is not valid for the biller (422 INVALID_CUSTOMER_REFERENCE). Never carries the value. */
public class InvalidCustomerReferenceException extends RuntimeException {

    public InvalidCustomerReferenceException() {
        super("InvalidCustomerReferenceException");
    }
}
