package com.homebanking.fixeddeposits.application.port.in;

import com.homebanking.fixeddeposits.domain.FixedDeposit;

public interface CreateFixedDepositUseCase {

    /**
     * Validates (in this order: account in the replica and owned by the caller, term offered, minimum, payout at most
     * 1000000.00), saves the deposit in {@code PENDING} (rate and interest frozen) and the {@code DebitAccount}
     * command, in one transaction. Nothing is saved or published when a rule fails.
     *
     * @throws com.homebanking.fixeddeposits.domain.AccountNotFoundException     unknown or not the caller's account
     * @throws com.homebanking.fixeddeposits.domain.TermNotOfferedException      term not offered
     * @throws com.homebanking.fixeddeposits.domain.AmountBelowMinimumException  under the currency's minimum
     * @throws com.homebanking.fixeddeposits.domain.PayoutAboveMaximumException  capital + interest above 1000000.00
     * @throws com.homebanking.fixeddeposits.domain.InvalidAmountException       amount breaks the money rules
     */
    FixedDeposit create(CreateFixedDepositCommand command);
}
