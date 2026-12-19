package com.homebanking.cards.application.port.in;

/**
 * Reactions of the saga to the replies of accounts-service. Each one runs in one transaction. Duplicate or late
 * replies are ignored (INFO), never an error.
 *
 * @throws UnknownCardPaymentException (all methods) when the sagaId is not a known payment
 */
public interface CardPaymentReplyUseCase {

    /** The debit happened: the payment is COMPLETED and the card's debt goes down. */
    void onDebited(CardPaymentReply reply);

    void onDebitRejected(CardPaymentReply reply);
}
