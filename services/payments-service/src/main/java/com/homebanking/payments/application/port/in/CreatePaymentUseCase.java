package com.homebanking.payments.application.port.in;

import com.homebanking.payments.domain.Payment;

public interface CreatePaymentUseCase {

    /**
     * Validates (in this order: account in the replica and owned by the caller, biller in the catalog, currency,
     * customer reference), saves the payment in {@code PENDING} and the {@code DebitAccount} command, in one
     * transaction. Nothing is saved or published when a rule fails.
     *
     * @throws com.homebanking.payments.domain.AccountNotFoundException          unknown or not the caller's account
     * @throws com.homebanking.payments.domain.BillerNotFoundException           biller not in the catalog
     * @throws com.homebanking.payments.domain.CurrencyMismatchException         account currency is not the biller's
     * @throws com.homebanking.payments.domain.InvalidCustomerReferenceException reference does not match
     * @throws com.homebanking.payments.domain.InvalidAmountException            amount breaks the money rules
     */
    Payment create(CreatePaymentCommand command);
}
