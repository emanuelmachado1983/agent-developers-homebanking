package com.homebanking.fixeddeposits.application.port.in;

/**
 * Reactions of the sagas to the replies of accounts-service. Each one runs in one transaction: state change and the
 * command it triggers. Duplicate or late replies are ignored (INFO), never an error.
 *
 * @throws UnknownFixedDepositException (all methods) when the sagaId is not a known fixed deposit
 */
public interface FixedDepositReplyUseCase {

    void onDebited(FixedDepositReply reply);

    void onDebitRejected(FixedDepositReply reply);

    void onCredited(FixedDepositReply reply);

    void onCreditRejected(FixedDepositReply reply);
}
