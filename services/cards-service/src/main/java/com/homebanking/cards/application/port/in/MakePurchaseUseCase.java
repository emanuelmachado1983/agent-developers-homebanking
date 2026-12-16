package com.homebanking.cards.application.port.in;

import com.homebanking.cards.domain.Purchase;

public interface MakePurchaseUseCase {

    /**
     * Validates in this order: amount, card (owned), merchant, installments offered, card not blocked, amount within
     * the available credit; stores the purchase and adds it to the debt in one transaction, under the card's lock.
     *
     * @throws com.homebanking.cards.domain.InvalidAmountException           amount breaks the money rules
     * @throws com.homebanking.cards.domain.CardNotFoundException            unknown or not the caller's card
     * @throws com.homebanking.cards.domain.MerchantNotFoundException        merchant not in the catalog
     * @throws com.homebanking.cards.domain.InstallmentsNotOfferedException  that number of installments is not offered
     * @throws com.homebanking.cards.domain.CardBlockedException             the card is blocked
     * @throws com.homebanking.cards.domain.InsufficientCreditException      amount above the available credit
     */
    Purchase purchase(MakePurchaseCommand command);
}
