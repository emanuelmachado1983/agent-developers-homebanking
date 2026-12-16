package com.homebanking.cards.application.port.in;

import com.homebanking.cards.domain.CardPayment;

public interface CreateCardPaymentUseCase {

    /**
     * Validates (in this order: amount, card owned, account in the replica and owned, ARS account, no payment in
     * flight, something to pay, amount within the outstanding), saves the payment in {@code PENDING} and the
     * {@code DebitAccount} command, in one transaction under the card's lock. Nothing is saved or published when a
     * rule fails.
     *
     * @throws com.homebanking.cards.domain.InvalidAmountException           amount breaks the money rules
     * @throws com.homebanking.cards.domain.CardNotFoundException            unknown or not the caller's card
     * @throws com.homebanking.cards.domain.AccountNotFoundException         unknown or not the caller's account
     * @throws com.homebanking.cards.domain.CurrencyNotSupportedException    the account is not in ARS
     * @throws com.homebanking.cards.domain.PaymentInProgressException       another payment of the card is PENDING
     * @throws com.homebanking.cards.domain.NothingToPayException            no statement yet or nothing outstanding
     * @throws com.homebanking.cards.domain.PaymentExceedsBalanceException   amount above the outstanding
     */
    CardPayment create(CreateCardPaymentCommand command);
}
