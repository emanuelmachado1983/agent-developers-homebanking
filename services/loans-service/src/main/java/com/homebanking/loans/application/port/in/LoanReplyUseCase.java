package com.homebanking.loans.application.port.in;

/**
 * Reactions of the sagas to the replies of accounts-service. Each one runs in one transaction: state change and the
 * command it triggers. Duplicate or late replies are ignored (INFO), never an error.
 *
 * @throws UnknownLoanException (all methods) when the sagaId is not a known loan
 */
public interface LoanReplyUseCase {

    void onDebited(LoanReply reply);

    void onDebitRejected(LoanReply reply);

    void onCredited(LoanReply reply);

    void onCreditRejected(LoanReply reply);
}
