package com.homebanking.accounts.application.port.out;

public interface AccountNumberGenerator {

    /** @return a 10-digit account number not used by any account */
    String nextAccountNumber();
}
