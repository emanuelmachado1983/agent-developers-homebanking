package com.homebanking.accounts.application.port.in;

/**
 * {@code CreditAccount.v1}: same rules as {@link DebitAccountUseCase}, with {@code AccountCredited.v1} /
 * {@code AccountCreditRejected.v1} replies and no ownership check.
 */
public interface CreditAccountUseCase {

    void credit(MoneyCommand command);
}
