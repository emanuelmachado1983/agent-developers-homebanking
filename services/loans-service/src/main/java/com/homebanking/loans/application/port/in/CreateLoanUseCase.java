package com.homebanking.loans.application.port.in;

import com.homebanking.loans.domain.Loan;

public interface CreateLoanUseCase {

    /**
     * Validates (in this order: account in the replica and owned by the caller, ARS account, term offered, amount
     * within the limits, no other active loan), saves the loan in {@code PENDING} (rate and schedule frozen) and the
     * {@code CreditAccount} command, in one transaction. Nothing is saved or published when a rule fails. The
     * one-active-loan rule is also enforced by the database, so two parallel requests of one user create one loan.
     *
     * @throws com.homebanking.loans.domain.AccountNotFoundException        unknown or not the caller's account
     * @throws com.homebanking.loans.domain.CurrencyNotSupportedException   the account is not in ARS
     * @throws com.homebanking.loans.domain.TermNotOfferedException         term not offered
     * @throws com.homebanking.loans.domain.AmountBelowMinimumException     under the minimum
     * @throws com.homebanking.loans.domain.AmountAboveMaximumException     above the maximum
     * @throws com.homebanking.loans.domain.ActiveLoanExistsException       the user already has an active loan
     * @throws com.homebanking.loans.domain.InvalidAmountException          amount breaks the money rules
     */
    Loan create(CreateLoanCommand command);
}
