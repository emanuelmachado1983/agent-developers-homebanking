package com.homebanking.transfers.application.port.in;

/**
 * Reactions of the saga to the replies of accounts-service. Each one runs in one transaction: state change and the
 * command/event it triggers. Duplicate or late replies are ignored (INFO), never an error.
 *
 * @throws UnknownTransferException (all methods) when the sagaId is not a known transfer
 */
public interface TransferReplyUseCase {

    void onDebited(TransferReply reply);

    void onDebitRejected(TransferReply reply);

    void onCredited(TransferReply reply);

    void onCreditRejected(TransferReply reply);
}
